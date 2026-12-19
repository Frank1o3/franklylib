package com.frank1o3.franklylib.config;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Restricts the number of elements in a collection, map, or array config entry. */
@Retention(RetentionPolicy.RUNTIME)
@Target({ ElementType.FIELD, ElementType.RECORD_COMPONENT })
public @interface Size {
    int min() default 0;

    int max() default Integer.MAX_VALUE;
}
