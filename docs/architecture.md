# Architecture: Stack Trace Decorating Contexts

This document explains how the demo app decorates JVM stack frames with rich, per-frame metadata, and how this pattern relates to what OpenTelemetry could do natively if the JVM supported it.

## The problem

When you see a stack trace in production, you know *where* the code was — class, method, line number — but not *why* it was running. Which HTTP request triggered it? What trace ID was active? Which service handled it? Today, you have to correlate stack traces with separate log lines or trace exporters. The decorating context feature puts that metadata directly on the stack frames.

## Overview

```
┌─────────────────────────────────────────────────────────────────┐
│                        JVM (custom OpenJDK)                     │
│                                                                 │
│  Thread                                                         │
│   └─ decoratingContext ──► [ctx₁] ──► [ctx₂] ──► null           │
│                             │           │                       │
│                          method₁     method₂                    │
│                          metadata₁   metadata₂                  │
│                                                                 │
│  On exception creation (fill_in_stack_trace):                   │
│   1. Transfer context chain from Thread → Throwable             │
│   2. When filling StackTraceElements, match each context's      │
│      Method* against each frame's Method*                       │
│   3. Matched frames get the context attached                    │
│                                                                 │
│  On StackTraceElement.toString():                               │
│   Call global renderer on the metadata → append [key=val ...]   │
└─────────────────────────────────────────────────────────────────┘

┌─────────────────────────────────────────────────────────────────┐
│                     Application (Spring Boot)                   │
│                                                                 │
│  @DecorateStackTrace annotation                                 │
│   └─ AOP interceptor pushes context before method execution     │
│                                                                 │
│  Servlet filter                                                 │
│   └─ Manually pushes context (AOP can't intercept filters)      │
│                                                                 │
│  OrdersApplication.main()                                       │
│   └─ Registers global renderer: Map → "key=val key=val ..."    │
└─────────────────────────────────────────────────────────────────┘
```

## JVM-level API

The custom OpenJDK adds these classes to `java.lang`:

### `StackTraceDecoratingContext`

```java
public final class StackTraceDecoratingContext {
    public StackTraceDecoratingContext(Method method, Object metadata);
    public Method method();    // the target method this context decorates
    public Object metadata();  // opaque metadata (e.g., a Map)
    StackTraceDecoratingContext next;  // linked list, package-private
}
```

Each context targets a specific `java.lang.reflect.Method`. When the JVM fills in a stack trace, it compares each context's target method against the actual `Method*` on each frame. Only matching frames get decorated.

### `Thread` additions

```java
public void pushDecoratingContext(StackTraceDecoratingContext ctx);
public StackTraceDecoratingContext getDecoratingContext();
public StackTraceDecoratingContext takeDecoratingContext();

public static void setStackTraceDecoratingContextRenderer(
    StackTraceDecoratingContextRenderer renderer);
public static StackTraceDecoratingContextRenderer
    getStackTraceDecoratingContextRenderer();
```

`pushDecoratingContext` prepends to the linked list (stack discipline). Multiple contexts can coexist — each targeting a different method on the call stack.

### `StackTraceDecoratingContextRenderer`

```java
@FunctionalInterface
public interface StackTraceDecoratingContextRenderer {
    String render(Object metadata);
}
```

A JVM-global renderer, set once at startup. `StackTraceElement.toString()` calls it to turn opaque metadata into the string that appears in `[brackets]` after the frame.

### Ownership transfer

When `Throwable.fillInStackTrace()` runs in the VM, HotSpot's `fill_in_stack_trace` (in `javaClasses.cpp`):

1. Captures the backtrace as usual
2. Reads `Thread.decoratingContext` (the linked list head)
3. Sets it on `Throwable.decoratingContext`
4. Nulls the thread's field

This is an atomic ownership transfer — the Throwable takes the snapshot of active contexts at the moment of exception creation. Later, when `getOurStackTrace()` materializes the `StackTraceElement[]`, the contexts are matched against frames and attached.

### Method matching (HotSpot C++)

In `javaClasses.cpp`, `match_decorating_context` resolves each context's `java.lang.reflect.Method` to a HotSpot `Method*` pointer via the declaring class and slot index, then compares it against the frame's `Method*`. This is an identity comparison — fast and exact.

The matching walks the context linked list and the frame array in lockstep: contexts are ordered innermost-first (matching the stack frame order top-to-bottom), so the first context matches the first eligible frame, and advances to the next context for subsequent frames.

## The `@DecorateStackTrace` annotation

```java
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface DecorateStackTrace {
    String value() default "";           // operation name
    String[] properties() default {};    // alternating key-value pairs
}
```

This is the user-facing API. Annotate a method, and its stack frame gets metadata attached when exceptions are created during its execution.

### How annotation processing works (Spring AOP)

The annotation itself does nothing at the JVM level. The magic is in `DecorateStackTraceInterceptor`, a Spring AOP `@Aspect`:

```java
@Aspect
@Component
public class DecorateStackTraceInterceptor {

    @Around("@annotation(traced)")
    public Object traceMethod(ProceedingJoinPoint pjp,
                              DecorateStackTrace traced) throws Throwable {
        Method method = ((MethodSignature) pjp.getSignature()).getMethod();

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
```

When Spring sees a bean with `@DecorateStackTrace` on a method, it creates a CGLIB proxy subclass. Calls to the annotated method go through the proxy, which routes through the interceptor chain. The interceptor:

1. Resolves the actual `java.lang.reflect.Method` from the join point
2. Builds a metadata map with trace/span IDs and the annotation's properties
3. Pushes a `StackTraceDecoratingContext` targeting that method
4. Calls `pjp.proceed()` to continue to the real method

The resulting stack trace includes the interceptor frame:

```
at com.example.orders.DebugController.threadDump(DebugController.java:41)
    [trace=... span=... op=threadDump layer=controller component=debug]
at java.base/java.lang.reflect.Method.invoke(Method.java:565)
at org.springframework.aop.framework.ReflectiveMethodInvocation.proceed(...)
at com.example.orders.DecorateStackTraceInterceptor.traceMethod(...)
at com.example.orders.DebugController$$SpringCGLIB$$0.threadDump(<generated>)
```

The `DebugController$$SpringCGLIB$$0` frame is the CGLIB proxy entry point. It delegates to the interceptor, which pushes context, then calls `proceed()`, which reflectively invokes the real `threadDump()` method.

### Why servlet filters can't use the annotation

Spring AOP is proxy-based. It only intercepts calls made *through the proxy*. The servlet container (Tomcat/Jetty) calls `Filter.doFilter()` directly on the bean instance, bypassing any CGLIB proxy. So the AOP interceptor never fires for filter methods.

The filter works around this by pushing the context manually:

```java
@DecorateStackTrace(properties = {"layer", "filter", "component", "http"})
@Override
public void doFilter(ServletRequest request, ServletResponse response,
                     FilterChain chain) throws IOException, ServletException {
    // ... build metadata with trace ID, span ID, HTTP method, URI ...

    // Read static properties from the annotation
    String[] props = DO_FILTER_METHOD.getAnnotation(DecorateStackTrace.class)
                                      .properties();
    for (int i = 0; i + 1 < props.length; i += 2) {
        metadata.put(props[i], props[i + 1]);
    }

    Thread.currentThread().pushDecoratingContext(
            new StackTraceDecoratingContext(DO_FILTER_METHOD, metadata));
    try {
        chain.doFilter(request, response);
    } finally {
        Thread.currentThread().takeDecoratingContext();
    }
}
```

The annotation is still present on the method — it provides the static `properties` that the filter reads reflectively. But the push/pop lifecycle is handled manually rather than by AOP.

## How this relates to OpenTelemetry

OpenTelemetry's Java agent uses bytecode instrumentation (via `java.lang.instrument` / ByteBuddy) to wrap methods annotated with `@WithSpan`. The agent injects code that:

1. Creates a new Span
2. Sets it as the current span in the Context
3. Calls the original method
4. Ends the span in a finally block

Our `@DecorateStackTrace` annotation mirrors this pattern:

| OTEL `@WithSpan` | This demo's `@DecorateStackTrace` |
|---|---|
| ByteBuddy bytecode instrumentation | Spring AOP (CGLIB proxy) |
| Creates a Span with trace/span IDs | Creates a `StackTraceDecoratingContext` with trace/span IDs |
| Stores span in ThreadLocal `Context` | Pushes context onto `Thread.decoratingContext` |
| Span data exported to Jaeger/Zipkin | Context data rendered inline in stack traces |
| `@WithSpan("operationName")` | `@DecorateStackTrace("operationName")` |
| `@SpanAttribute` on parameters | `properties = {"key", "value", ...}` |

If this JVM feature were standardized, OTEL could push a `StackTraceDecoratingContext` alongside every span. Stack traces would then automatically include trace/span IDs on the relevant frames — no log correlation needed.

### What OTEL integration would look like

An OTEL agent with this JVM feature could do:

```java
// Inside the OTEL agent's @WithSpan instrumentation (simplified)
Method targetMethod = ...;  // the instrumented method
Span span = tracer.spanBuilder(spanName).startSpan();

Map<String, String> metadata = Map.of(
    "trace", span.getSpanContext().getTraceId(),
    "span",  span.getSpanContext().getSpanId(),
    "op",    spanName
);

Thread.currentThread().pushDecoratingContext(
    new StackTraceDecoratingContext(targetMethod, metadata));

try (Scope scope = span.makeCurrent()) {
    return proceed();  // call the original method
} finally {
    Thread.currentThread().takeDecoratingContext();
    span.end();
}
```

Every exception thrown during a traced method would then carry trace/span IDs on the relevant stack frames, making stack traces self-describing for observability.

## Application structure

```
src/main/java/com/example/orders/
├── OrdersApplication.java              # Entry point, registers global renderer
├── DecorateStackTrace.java             # @DecorateStackTrace annotation
├── DecorateStackTraceInterceptor.java  # AOP aspect that processes the annotation
├── DecoratingContextFilter.java        # Servlet filter, root span (manual push)
├── DebugController.java                # Debug endpoints returning stack traces
├── OrderController.java                # Normal REST CRUD controller
├── OrderService.java                   # Validation logic
└── OrderNotFoundException.java         # Custom 404 exception
```

### Renderer registration

In `OrdersApplication.main()`, a global renderer is registered that converts `Map` metadata into `key=value` pairs:

```java
Thread.setStackTraceDecoratingContextRenderer(metadata -> {
    if (metadata instanceof Map<?, ?> m) {
        StringBuilder sb = new StringBuilder();
        m.forEach((k, v) -> {
            if (sb.length() > 0) sb.append(' ');
            sb.append(k).append("=").append(v);
        });
        return sb.toString();
    }
    return String.valueOf(metadata);
});
```

This is called by `StackTraceElement.toString()` whenever a frame has a non-null decorating context. The rendered string appears in `[brackets]` after the frame location.

### Multiple spans per trace

The demo creates two spans per request, sharing the same trace ID:

1. **Filter span** — pushed by `DecoratingContextFilter`, targets `doFilter`. Contains trace ID, span ID, service name, HTTP method + URI, and static properties from the annotation.

2. **Controller span** — pushed by the AOP interceptor for `@DecorateStackTrace`-annotated controller methods. Contains the same trace ID (read from a `ThreadLocal`), a new span ID, the operation name, and annotation properties.

Both contexts are on the thread's linked list simultaneously. When an exception is created, both are transferred to the `Throwable` and matched against their respective frames.
