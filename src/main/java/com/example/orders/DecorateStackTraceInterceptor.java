package com.example.orders;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.stereotype.Component;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * AOP interceptor that automatically pushes a decorating context
 * for methods annotated with {@link DecorateStackTrace}. This simulates what
 * an OTEL Java agent does via bytecode instrumentation — the user
 * just adds an annotation, and the framework handles the rest.
 */
@Aspect
@Component
public class DecorateStackTraceInterceptor {

    @Around("@annotation(traced)")
    public Object traceMethod(ProceedingJoinPoint pjp, DecorateStackTrace traced) throws Throwable {
        MethodSignature sig = (MethodSignature) pjp.getSignature();
        Method method = sig.getMethod();

        String op = traced.value().isEmpty() ? method.getName() : traced.value();

        Map<String, String> metadata = new LinkedHashMap<>();
        metadata.put("trace", DecoratingContextFilter.currentTraceId());
        metadata.put("span", DecoratingContextFilter.randomHex(8));
        metadata.put("op", op);

        // Add user-supplied properties from the annotation
        String[] props = traced.properties();
        for (int i = 0; i + 1 < props.length; i += 2) {
            metadata.put(props[i], props[i + 1]);
        }

        Thread.currentThread().pushDecoratingContext(
                new StackTraceDecoratingContext(method, metadata));

        return pjp.proceed();
    }
}
