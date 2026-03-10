package com.example.orders;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a method for automatic stack trace decoration.
 * Similar to OpenTelemetry's {@code @WithSpan} — the interceptor
 * pushes a {@link StackTraceDecoratingContext} targeting the
 * annotated method with trace/span metadata.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface DecorateStackTrace {
    /** Operation name. Defaults to the method name. */
    String value() default "";

    /**
     * Arbitrary key-value properties to include in the decorating
     * context metadata. Specified as alternating key, value pairs:
     * {@code properties = {"layer", "controller", "component", "orders"}}.
     */
    String[] properties() default {};
}
