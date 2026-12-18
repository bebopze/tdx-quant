package com.bebopze.tdx.quant.common.util;

import com.alibaba.fastjson2.JSON;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.gson.Gson;
import lombok.SneakyThrows;
import org.springframework.objenesis.SpringObjenesis;

import java.io.File;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;
import java.net.URI;
import java.nio.charset.Charset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collection;
import java.util.Comparator;
import java.util.Currency;
import java.util.Date;
import java.util.Deque;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.Properties;
import java.util.Queue;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;


/**
 * 深拷贝工具
 *
 * <p>
 * 默认 {@link #deepCopy(Object)} 基于反射复制完整对象图，不会丢失 {@code transient} 字段
 * （这是 Java 原生 Serializable、Fastjson、Jackson、Gson 默认序列化的共同问题）。
 * 同时处理 常见集合、Map、数组、Optional、日期、枚举、不可变 JDK 类型、循环引用 和 对象共享引用。
 * </p>
 *
 * <p>
 * 注意：本工具不会复制 {@code static} 字段；对无法安全复制的第三方私有实现（如
 * {@code Collections.unmodifiable*} 的私有包装类型）会退化为等价的通用集合类型。
 * </p>
 *
 * @author: bebopze
 * @date: 2025/8/29
 */
public final class DeepCopyUtil {


    private static final SpringObjenesis OBJENESIS = new SpringObjenesis();

    private DeepCopyUtil() {
    }


    /**
     * 基于 对象图反射 的深拷贝
     *
     * <p>
     * 与旧实现 {@code SerializationUtils.clone(object)} 不同，本方法：
     * 1. 保留 transient 字段；
     * 2. 处理循环引用和同一对象的多个引用；
     * 3. 支持集合、Map、数组、Optional、日期、枚举、不可变 JDK 类型；
     * 4. 对没有无参构造器的类，尝试使用 Unsafe.allocateInstance。
     * </p>
     *
     * @param object 源对象
     * @param <T>    类型
     * @return 深拷贝后的对象；源对象为 null 时返回 null
     */
    @SuppressWarnings("unchecked")
    public static <T> T deepCopy(T object) {
        if (object == null) {
            return null;
        }
        return (T) new Copier().copy(object);
    }


    /**
     * 保留旧版 JSON 深拷贝 API，供历史调用方兼容使用
     *
     * <p>
     * 注意：JSON 方式会遵循 @JSONField(serialize=false)/transient，不适合复制
     * BacktestCompareDTO 这类带运行上下文 transient 字段的对象；需要完整拷贝请使用
     * {@link #deepCopy(Object)}
     * </p>
     */
    @Deprecated
    public static <T> T deepCopyByJson(T object, Class<T> clazz) {
        return deepCopy(object, clazz);
    }


    /**
     * 使用 JSON 序列化进行深拷贝（保留旧签名）
     */
    @Deprecated
    @SneakyThrows
    public static <T> T deepCopy(T object, Class<T> clazz) {
        if (object == null) {
            return null;
        }


        // JSON
        String json = JSON.toJSONString(object);
        return JSON.to(clazz, json);
    }


    /**
     * 使用 Jackson 序列化进行深拷贝
     */
    @Deprecated
    @SneakyThrows
    public static <T> T deepCopy2(T object, Class<T> clazz) {
        if (object == null) {
            return null;
        }


        // JSON
        ObjectMapper objectMapper = new ObjectMapper();
        String json = objectMapper.writeValueAsString(object);
        return objectMapper.readValue(json, clazz);
    }


    /**
     * 使用 Gson 进行深拷贝
     */
    @Deprecated
    public static <T> T deepCopy3(T object, Class<T> clazz) {
        if (object == null) {
            return null;
        }

        Gson gson = new Gson();
        String json = gson.toJson(object);
        return gson.fromJson(json, clazz);
    }


    /**
     * 单次拷贝上下文；ses 使用 IdentityHashMap 保证循环引用和对象共享关系不被破坏。
     */
    private static final class Copier {

        private final IdentityHashMap<Object, Object> seen = new IdentityHashMap<>();

        private Object copy(Object source) {
            if (source == null) {
                return null;
            }

            Class<?> type = source.getClass();

            // 不可变类型直接复用；枚举和 Class 本身是单例语义，不能 new。
            if (isImmutable(type)) {
                return source;
            }

            Object existing = seen.get(source);
            if (existing != null) {
                return existing;
            }

            if (type.isArray()) {
                return copyArray(source, type);
            }
            if (source instanceof Optional) {
                return copyOptional((Optional<?>) source);
            }
            if (source instanceof Collection) {
                return copyCollection((Collection<?>) source);
            }
            if (source instanceof Map) {
                return copyMap((Map<?, ?>) source);
            }
            if (source instanceof Date) {
                return ((Date) source).clone();
            }
            if (source instanceof Calendar) {
                return ((Calendar) source).clone();
            }
            if (source instanceof AtomicBoolean) {
                return new AtomicBoolean(((AtomicBoolean) source).get());
            }
            if (source instanceof AtomicInteger) {
                return new AtomicInteger(((AtomicInteger) source).get());
            }
            if (source instanceof AtomicLong) {
                return new AtomicLong(((AtomicLong) source).get());
            }
            if (source instanceof AtomicReference) {
                return copyAtomicReference((AtomicReference<?>) source);
            }
            if (type.isRecord()) {
                return copyRecord(source, type);
            }

            return copyBean(source, type);
        }

        private Object copyArray(Object source, Class<?> arrayType) {
            int length = Array.getLength(source);
            Class<?> componentType = arrayType.getComponentType();
            Object target = Array.newInstance(componentType, length);
            seen.put(source, target);

            if (!componentType.isPrimitive()) {
                for (int i = 0; i < length; i++) {
                    Array.set(target, i, copy(Array.get(source, i)));
                }
            } else {
                System.arraycopy(source, 0, target, 0, length);
            }
            return target;
        }

        private Object copyOptional(Optional<?> source) {
            if (!source.isPresent()) {
                return Optional.empty();
            }
            return Optional.ofNullable(copy(source.get()));
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private Object copyCollection(Collection<?> source) {
            Collection<Object> target;
            if (source instanceof EnumSet) {
                target = (Collection<Object>) ((EnumSet<?>) source).clone();
                seen.put(source, target);
                return target;
            }

            if (source instanceof SortedSet) {
                Comparator<?> comparator = ((SortedSet<?>) source).comparator();
                target = new TreeSet<>((Comparator) comparator);
            } else if (source instanceof CopyOnWriteArrayList) {
                target = new CopyOnWriteArrayList<>();
            } else if (source instanceof CopyOnWriteArraySet) {
                target = new CopyOnWriteArraySet<>();
            } else if (source instanceof ArrayDeque) {
                target = new ArrayDeque<>();
            } else if (source instanceof LinkedHashSet) {
                target = new LinkedHashSet<>();
            } else if (source instanceof HashSet) {
                target = new HashSet<>();
            } else if (source instanceof LinkedList) {
                target = new LinkedList<>();
            } else if (source instanceof ArrayList) {
                target = new ArrayList<>();
            } else if (source instanceof List) {
                target = new ArrayList<>();
            } else if (source instanceof Set) {
                target = new LinkedHashSet<>();
            } else if (source instanceof Deque) {
                target = new ArrayDeque<>();
            } else if (source instanceof Queue) {
                target = new ArrayDeque<>();
            } else {
                target = new ArrayList<>();
            }

            seen.put(source, target);
            for (Object item : source) {
                target.add(copy(item));
            }
            return target;
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private Object copyMap(Map<?, ?> source) {
            Map<Object, Object> target;

            if (source instanceof EnumMap) {
                target = new EnumMap((EnumMap) source);
            } else if (source instanceof SortedMap) {
                target = new TreeMap<>((Comparator) ((SortedMap<?, ?>) source).comparator());
            } else if (source instanceof ConcurrentMap) {
                target = new ConcurrentHashMap<>();
            } else if (source instanceof Properties) {
                target = new Properties();
            } else if (source instanceof IdentityHashMap) {
                target = new IdentityHashMap<>();
            } else if (source instanceof LinkedHashMap) {
                target = new LinkedHashMap<>();
            } else if (source instanceof HashMap) {
                target = new HashMap<>();
            } else {
                target = new LinkedHashMap<>();
            }

            seen.put(source, target);

            // EnumMap 构造器中已有键值，需先按原 keys 清空，避免旧的 value 逃过深拷贝。
            if (source instanceof EnumMap) {
                target.clear();
            }

            for (Map.Entry<?, ?> entry : source.entrySet()) {
                target.put(copy(entry.getKey()), copy(entry.getValue()));
            }
            return target;
        }

        private Object copyAtomicReference(AtomicReference<?> source) {
            AtomicReference<Object> target = new AtomicReference<>();
            seen.put(source, target);
            target.set(copy(source.get()));
            return target;
        }

        private Object copyRecord(Object source, Class<?> type) {
            try {
                RecordComponent[] components = type.getRecordComponents();
                Class<?>[] parameterTypes = new Class<?>[components.length];
                for (int i = 0; i < components.length; i++) {
                    parameterTypes[i] = components[i].getType();
                }
                Constructor<?> constructor = type.getDeclaredConstructor(parameterTypes);
                constructor.setAccessible(true);
                Object[] args = new Object[components.length];
                for (int i = 0; i < components.length; i++) {
                    args[i] = copy(components[i].getAccessor().invoke(source));
                }
                return constructor.newInstance(args);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("深拷贝 Record 失败：" + type.getName(), e);
            }
        }

        private Object copyBean(Object source, Class<?> type) {
            Object target = allocate(type);
            seen.put(source, target);
            for (Field field : fieldsOf(type)) {
                try {
                    Object value = field.get(source);
                    field.set(target, copy(value));
                } catch (Exception e) {
                    throw new IllegalStateException("深拷贝字段失败：" + type.getName() + "." + field.getName(), e);
                }
            }
            return target;
        }

        private Object allocate(Class<?> type) {
            try {
                Constructor<?> constructor = type.getDeclaredConstructor();
                constructor.setAccessible(true);
                return constructor.newInstance();
            } catch (ReflectiveOperationException ignored) {
                // 无无参构造器：使用 Spring 内置的 Objenesis（不调用构造器）分配实例。
            }

            try {
                return OBJENESIS.newInstance(type);
            } catch (Throwable e) {
                throw new IllegalStateException("无法实例化深拷贝对象：" + type.getName(), e);
            }
        }
    }


    private static final ClassValue<Field[]> FIELDS = new ClassValue<>() {
        @Override
        protected Field[] computeValue(Class<?> type) {
            List<Field> fields = new ArrayList<>();

            for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
                for (Field field : current.getDeclaredFields()) {

                    if (Modifier.isStatic(field.getModifiers())) {
                        continue;
                    }

                    field.setAccessible(true);
                    fields.add(field);
                }
            }

            return fields.toArray(new Field[0]);
        }
    };

    private static Field[] fieldsOf(Class<?> type) {
        return FIELDS.get(type);
    }


    private static boolean isImmutable(Class<?> type) {
        if (type.isEnum()) {
            return true;
        }
        if (type.isPrimitive()) {
            return true;
        }
        if (type == String.class || type == Boolean.class || type == Character.class
                || type == Byte.class || type == Short.class || type == Integer.class
                || type == Long.class || type == Float.class || type == Double.class || type == Void.class) {
            return true;
        }
        if (type == BigDecimal.class || type == BigInteger.class || type == MathContext.class || type == RoundingMode.class) {
            return true;
        }
        if (type == UUID.class || type == Locale.class || type == Currency.class
                || type == URI.class || type == Pattern.class || type == Charset.class) {
            return true;
        }
        if (type == File.class) {
            return true;
        }
        if (type == Class.class) {
            return true;
        }
        if (type == OptionalInt.class || type == OptionalLong.class || type == OptionalDouble.class) {
            return true;
        }
        if (type.getName().startsWith("java.time.")) {
            return true;
        }

        return false;
    }


}