package com.gallop.fastddd.maven.plugin;

import java.lang.reflect.Field;

/**
 * 直接给 Mojo 的 {@code @Parameter} 字段赋值（Maven 不在场时无默认值注入），避免构造 Maven 内部对象。
 *
 * @author gallop
 * @since 1.0.8
 */
final class MojoFields {

    private MojoFields() {
    }

    static void set(Object mojo, String field, Object value) throws Exception {
        Class<?> type = mojo.getClass();
        while (type != null) {
            try {
                Field f = type.getDeclaredField(field);
                f.setAccessible(true);
                f.set(mojo, value);
                return;
            } catch (NoSuchFieldException e) {
                type = type.getSuperclass();
            }
        }
        throw new NoSuchFieldException(field + " on " + mojo.getClass().getName());
    }
}
