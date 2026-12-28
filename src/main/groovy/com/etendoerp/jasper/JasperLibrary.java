package com.etendoerp.jasper;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InvalidClassException;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** One JasperReports version, isolated in its own class loader. */
class JasperLibrary implements AutoCloseable {
  private static final String ENGINE = "net.sf.jasperreports.engine.";

  final URLClassLoader loader;

  JasperLibrary(Collection<File> jars) throws IOException {
    List<URL> urls = new ArrayList<>();
    for (File jar : jars) {
      urls.add(jar.toURI().toURL());
    }
    loader = new URLClassLoader(urls.toArray(new URL[0]), ClassLoader.getPlatformClassLoader());
  }

  Object load(byte[] jrxml) throws Exception {
    return call(ENGINE + "xml.JRXmlLoader", "load", new Class<?>[] { InputStream.class },
        new ByteArrayInputStream(jrxml));
  }

  String write(Object design) throws Exception {
    return (String) call(ENGINE + "xml.JRXmlWriter", "writeReport",
        new Class<?>[] { loader.loadClass(ENGINE + "JRReport"), String.class }, design, "UTF-8");
  }

  /** Returns the problems that Jasper finds in the design before compiling it. */
  List<String> verify(Object design) throws Exception {
    Collection<?> faults = (Collection<?>) call(ENGINE + "JasperCompileManager", "verifyDesign",
        new Class<?>[] { loader.loadClass(ENGINE + "design.JasperDesign") }, design);
    List<String> messages = new ArrayList<>();
    for (Object fault : faults) {
      messages.add((String) fault.getClass().getMethod("getMessage").invoke(fault));
    }
    return messages;
  }

  /** Tells if a compiled report (.jasper) was made with a version whose classes are not compatible with this one. */
  boolean isNotLoadable(byte[] compiled) throws Exception {
    try {
      call(ENGINE + "util.JRLoader", "loadObject", new Class<?>[] { InputStream.class },
          new ByteArrayInputStream(compiled));
      return false;
    } catch (Exception e) {
      for (Throwable cause = e; cause != null; cause = cause.getCause()) {
        if (cause instanceof InvalidClassException) {
          return true;
        }
      }
      throw e;
    }
  }

  private Object call(String type, String method, Class<?>[] parameters, Object... arguments) throws Exception {
    Thread thread = Thread.currentThread();
    ClassLoader previous = thread.getContextClassLoader();
    thread.setContextClassLoader(loader);
    try {
      return loader.loadClass(type).getMethod(method, parameters).invoke(null, arguments);
    } catch (InvocationTargetException e) {
      throw e.getCause() instanceof Exception ? (Exception) e.getCause() : e;
    } finally {
      thread.setContextClassLoader(previous);
    }
  }

  @Override
  public void close() throws IOException {
    loader.close();
  }
}
