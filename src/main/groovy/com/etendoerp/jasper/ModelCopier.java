package com.etendoerp.jasper;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import sun.reflect.ReflectionFactory;

/**
 * Copies a report design between two versions of the JasperReports classes, field by field. It has
 * no rules about report elements: anything that has no place in the target version is reported in
 * {@link #getLost()}, never dropped silently.
 */
class ModelCopier {
  private static final String VALUE = "Value";

  private static final Map<String, String> MOVED_PACKAGES = Map.of(
      "net.sf.jasperreports.components.barcode4j.", "net.sf.jasperreports.barcode4j.",
      "net.sf.jasperreports.components.barbecue.", "net.sf.jasperreports.barbecue.");

  /** Constants that Jasper 6 deprecated and Jasper 7 removed, with the replacement its API names. */
  private static final Map<String, String> RENAMED_CONSTANTS = Map.of(
      "StretchTypeEnum.RELATIVE_TO_BAND_HEIGHT", "CONTAINER_HEIGHT",
      "StretchTypeEnum.RELATIVE_TO_TALLEST_OBJECT", "ELEMENT_GROUP_HEIGHT");

  /**
   * Fields that Jasper 7 removed because they carry no information about the report: the
   * serialization version, the class of an expression (Jasper takes it from where the expression is
   * used), the old form of splitType, the XML name of a component (it follows from its class), and
   * the old form of a crosstab bucket's bucketOrder.
   */
  private static final Set<String> REMOVED = Set.of("JRBaseExpression.valueClassName",
      "JRDesignBand.isSplitAllowed", "JRDesignComponentElement.componentKey",
      "JRBaseCrosstabBucket.orderValue");

  private final ClassLoader target;
  private final Map<Object, Object> copies = new IdentityHashMap<>();
  private final Set<String> lost = new TreeSet<>();

  ModelCopier(ClassLoader target) {
    this.target = target;
  }

  Set<String> getLost() {
    return lost;
  }

  Object copy(Object source) throws ReflectiveOperationException {
    if (source == null) {
      return null;
    }
    Object done = copies.get(source);
    if (done != null) {
      return done;
    }
    Class<?> type = source.getClass();
    if (source instanceof Enum) {
      Enum<?> constant = (Enum<?>) source;
      return enumConstant(targetClass(constant.getDeclaringClass()), RENAMED_CONSTANTS.getOrDefault(
          constant.getDeclaringClass().getSimpleName() + "." + constant.name(), constant.name()));
    }
    if (type.isArray()) {
      return copyArray(source);
    }
    if (source instanceof Map) {
      Map<Object, Object> result = new LinkedHashMap<>();
      copies.put(source, result);
      for (Map.Entry<?, ?> entry : ((Map<?, ?>) source).entrySet()) {
        result.put(copy(entry.getKey()), copy(entry.getValue()));
      }
      return result;
    }
    if (source instanceof Collection) {
      Collection<Object> result = source instanceof List ? new ArrayList<>() : new LinkedHashSet<>();
      copies.put(source, result);
      for (Object item : (Collection<?>) source) {
        result.add(copy(item));
      }
      return result;
    }
    if (type.getClassLoader() == null || type.getClassLoader() == ClassLoader.getPlatformClassLoader()) {
      return source;
    }
    return copyObject(source, type);
  }

  /** Jasper 6 has byte constants (JRChart.CHART_TYPE_PIE), Jasper 7 an enum (ChartTypeEnum.PIE). */
  private Object chartType(byte value, ClassLoader source) throws ReflectiveOperationException {
    String prefix = "CHART_TYPE_";
    for (Field constant : source.loadClass("net.sf.jasperreports.engine.JRChart").getFields()) {
      if (constant.getName().startsWith(prefix) && constant.getByte(null) == value) {
        return enumConstant(Class.forName("net.sf.jasperreports.charts.type.ChartTypeEnum", true, target),
            constant.getName().substring(prefix.length()));
      }
    }
    throw new IllegalArgumentException("Unknown chart type " + value);
  }

  private Object copyArray(Object source) throws ReflectiveOperationException {
    Class<?> component = source.getClass().getComponentType();
    int length = Array.getLength(source);
    Object result = Array.newInstance(component.isPrimitive() ? component : targetClass(component), length);
    copies.put(source, result);
    for (int i = 0; i < length; i++) {
      Array.set(result, i, copy(Array.get(source, i)));
    }
    return result;
  }

  private Object copyObject(Object source, Class<?> type) throws ReflectiveOperationException {
    Class<?> targetType = targetClass(type);
    Object result = instantiate(targetType);
    Object unset = instantiate(type);
    copies.put(source, result);
    for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
      for (Field field : c.getDeclaredFields()) {
        if (Modifier.isStatic(field.getModifiers()) || Modifier.isTransient(field.getModifiers())
            || field.isSynthetic() || field.getName().equals("PSEUDO_SERIAL_VERSION_UID")
            || REMOVED.contains(c.getSimpleName() + "." + field.getName())
            || hasField(c, field.getName() + VALUE)) { // old byte version of an enum field
          continue;
        }
        field.setAccessible(true);
        Object value = field.get(source);
        Field targetField = findTarget(targetType, field.getName());
        if (targetField == null) {
          if (!isDefault(value)) {
            lost.add(c.getSimpleName() + "." + field.getName() + " = " + value);
          }
          continue;
        }
        targetField.setAccessible(true);
        if (value == null || value.equals(field.get(unset)) && targetField.get(result) == null) {
          continue; // not set in the report: Jasper 7 applies its default
        }
        if (isDefault(value) && targetField.get(result) instanceof Collection) {
          continue; // empty collection
        }
        if (field.getName().equals("chartType")) {
          targetField.set(result, chartType((Byte) value, type.getClassLoader()));
          continue;
        }
        Object copied = targetField.getType() == String.class && value != null
            && !(value instanceof String) ? nameOf(value) : copy(value);
        try {
          targetField.set(result, copied);
        } catch (IllegalArgumentException e) {
          lost.add(c.getSimpleName() + "." + field.getName() + " (" + field.getType().getSimpleName()
              + " -> " + targetField.getType().getSimpleName() + ") = " + value);
        }
      }
    }
    Object width = inheritedBorderWidth(source, type);
    if (width != null) {
      Field targetWidth = findField(targetType, "lineWidth");
      targetWidth.setAccessible(true);
      targetWidth.set(result, width);
    }
    return result;
  }

  /**
   * An element that sets the color or the line of a border, but not its width, got the width from its
   * style. Jasper 7 draws no border in that case, so the width has to be written in the element.
   */
  private static Object inheritedBorderWidth(Object pen, Class<?> type) throws ReflectiveOperationException {
    Class<?> boxPen = Class.forName("net.sf.jasperreports.engine.base.JRBoxPen", true, type.getClassLoader());
    if (!boxPen.isInstance(pen) || get(boxPen, pen, "getOwnLineWidth") != null
        || get(boxPen, pen, "getOwnLineColor") == null && get(boxPen, pen, "getOwnLineStyleValue") == null) {
      return null;
    }
    Object width = get(boxPen, pen, "getLineWidth");
    return isDefault(width) ? null : width;
  }

  private static Object get(Class<?> type, Object object, String getter) throws ReflectiveOperationException {
    return type.getMethod(getter).invoke(object);
  }

  /**
   * Uses the shortest constructor, with default arguments, so that the fields that exist only in the
   * target version get their initial values. Falls back to creating the object as deserialization does.
   */
  private Object instantiate(Class<?> type) throws ReflectiveOperationException {
    Constructor<?>[] constructors = type.getDeclaredConstructors();
    Arrays.sort(constructors, Comparator.comparingInt(Constructor::getParameterCount));
    for (Constructor<?> constructor : constructors) {
      Object[] arguments = Arrays.stream(constructor.getParameterTypes())
          .map(t -> t.isPrimitive() ? Array.get(Array.newInstance(t, 1), 0) : null)
          .toArray();
      try {
        constructor.setAccessible(true);
        return constructor.newInstance(arguments);
      } catch (InvocationTargetException e) {
        // this constructor needs real arguments, try the next one
      }
    }
    return ReflectionFactory.getReflectionFactory()
        .newConstructorForSerialization(type, Object.class.getDeclaredConstructor())
        .newInstance();
  }

  private Class<?> targetClass(Class<?> type) throws ClassNotFoundException {
    if (type.isArray()) {
      return Array.newInstance(targetClass(type.getComponentType()), 0).getClass();
    }
    if (type.isPrimitive()) {
      return type;
    }
    String name = type.getName();
    for (Map.Entry<String, String> moved : MOVED_PACKAGES.entrySet()) {
      if (name.startsWith(moved.getKey())) {
        name = moved.getValue() + name.substring(moved.getKey().length());
      }
    }
    try {
      return Class.forName(name, true, target);
    } catch (ClassNotFoundException e) { // charts left the core library in Jasper 7
      return Class.forName(name.replace("jasperreports.engine.", "jasperreports.charts."), true, target);
    }
  }

  @SuppressWarnings({ "unchecked", "rawtypes" })
  private static Object enumConstant(Class<?> type, String name) {
    return Enum.valueOf((Class) type, name);
  }

  /** Jasper 6 keeps enums in "somethingValue" fields, Jasper 7 in "something". */
  private static Field findTarget(Class<?> type, String name) {
    Field field = findField(type, name);
    if (field == null && name.endsWith(VALUE)) {
      field = findField(type, name.substring(0, name.length() - VALUE.length()));
    }
    return field;
  }

  private static boolean hasField(Class<?> type, String name) {
    return Arrays.stream(type.getDeclaredFields()).anyMatch(f -> f.getName().equals(name));
  }

  /** Jasper 7 refers to groups by name, Jasper 6 holds the group itself. */
  private static Object nameOf(Object value) throws ReflectiveOperationException {
    try {
      return value.getClass().getMethod("getName").invoke(value);
    } catch (NoSuchMethodException e) {
      return value; // reported as lost by the caller
    }
  }

  private static Field findField(Class<?> type, String name) {
    for (Class<?> c = type; c != null; c = c.getSuperclass()) {
      for (Field field : c.getDeclaredFields()) {
        if (field.getName().equalsIgnoreCase(name) && !Modifier.isStatic(field.getModifiers())) {
          return field;
        }
      }
    }
    return null;
  }

  private static boolean isDefault(Object value) {
    return value == null || Boolean.FALSE.equals(value)
        || value instanceof Number && ((Number) value).doubleValue() == 0
        || value instanceof Collection && ((Collection<?>) value).isEmpty()
        || value instanceof Map && ((Map<?, ?>) value).isEmpty();
  }
}
