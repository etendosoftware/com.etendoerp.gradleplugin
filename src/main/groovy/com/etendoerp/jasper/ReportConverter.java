package com.etendoerp.jasper;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Converts a report (.jrxml) from the JasperReports 6 format to the JasperReports 7 format. The
 * Jasper 6 library reads it, {@link ModelCopier} moves the design to the Jasper 7 classes and the
 * Jasper 7 library writes it. If the result can't be trusted, an exception says why.
 */
public class ReportConverter implements AutoCloseable {
  private static final Pattern OLD_FORMAT = Pattern.compile(
      "<jasperReport[^>]*http://jasperreports\\.sourceforge\\.net/jasperreports|<!DOCTYPE\\s+jasperReport");

  private final JasperLibrary jasper6;
  private final JasperLibrary jasper7;

  public ReportConverter(Collection<File> jasper6Jars, Collection<File> jasper7Jars) throws IOException {
    jasper6 = new JasperLibrary(jasper6Jars);
    jasper7 = new JasperLibrary(jasper7Jars);
  }

  public static boolean isOldFormat(byte[] jrxml) {
    return OLD_FORMAT.matcher(new String(jrxml, StandardCharsets.UTF_8)).find();
  }

  /** Returns the report in Jasper 7 format; a report already in that format is returned as it is. */
  public byte[] convert(byte[] jrxml) throws Exception {
    if (!isOldFormat(jrxml)) {
      return jrxml;
    }
    Object source;
    try {
      source = jasper6.load(jrxml);
    } catch (Exception e) {
      throw new IllegalStateException("Jasper 6 can't read it: " + e.getMessage(), e);
    }
    ModelCopier copier = new ModelCopier(jasper7.loader);
    Object design = copier.copy(source);
    if (!copier.getLost().isEmpty()) {
      throw new IllegalStateException("No equivalent in Jasper 7 for: " + copier.getLost());
    }
    String converted = jasper7.write(design);
    byte[] result = converted.getBytes(StandardCharsets.UTF_8);
    Object readAgain = jasper7.load(result);
    if (!withoutRepeatedStyle(converted).equals(withoutRepeatedStyle(jasper7.write(readAgain)))) {
      throw new IllegalStateException("The converted report changes when Jasper 7 reads it again");
    }
    List<String> faults = jasper7.verify(readAgain);
    if (faults.size() > jasper6.verify(source).size()) { // the ones it already had are not from the conversion
      throw new IllegalStateException("Jasper 7 doesn't accept the converted report: " + faults);
    }
    return result;
  }

  /** Tells if a compiled report (.jasper) has to be compiled again because Jasper 7 can't load it. */
  public boolean mustBeRecompiled(byte[] compiled) throws Exception {
    return jasper7.isNotLoadable(compiled);
  }

  /** Jasper repeats the style of an element in its box and paragraph, and ignores it when it reads them. */
  static String withoutRepeatedStyle(String jrxml) {
    return jrxml.replaceAll("(<(?:box|paragraph)\\b[^>]*?) style=\"[^\"]*\"", "$1");
  }

  @Override
  public void close() throws IOException {
    jasper6.close();
    jasper7.close();
  }
}
