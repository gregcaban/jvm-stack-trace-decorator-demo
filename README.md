# JVM Stack Trace Decorator Demo

A Spring Boot application demonstrating a custom OpenJDK feature that annotates individual JVM stack frames with rich, per-frame metadata — trace IDs, span IDs, operation names, and arbitrary key-value properties. This is what observability tools like OpenTelemetry could do natively if the JVM supported decorating contexts on stack traces.

This repo is the companion demo for the blog series [Decorating JVM Stack Traces for Fun and Profit](https://gregcaban.github.io/blog/jvm-stack-decorator). It requires a [custom OpenJDK fork](https://github.com/gregcaban/jdk) with the stack trace decorating context feature.

| Branch | Blog Post |
|--------|-----------|
| [`feature/simplest-decorator`](https://github.com/gregcaban/jvm-stack-trace-decorator-demo/tree/feature/simplest-decorator) | [Part 2 — The Simplest Decorator](https://gregcaban.github.io/blog/jvm-stack-decorator-part-2) |
| [`feature/otel-decorator`](https://github.com/gregcaban/jvm-stack-trace-decorator-demo/tree/feature/otel-decorator) | [Part 3 — OTel-like Annotation](https://gregcaban.github.io/blog/jvm-stack-decorator-part-3) |

## What it looks like

Imagine you could annotate your web service handler method like this 

```java
@DecorateStackTrace(value = "getOrder", properties = {"layer", "controller", "component", "orders"})
@GetMapping(value = "/orders/{id}", produces = MediaType.TEXT_PLAIN_VALUE)
public String getOrder(@PathVariable long id)

```

and then have your JVM StackTrace decorated with this metadata for each matching frame, including your OTEL traceID and spanID if present: 
```
$ curl http://localhost:8080/debug/thread-dump

curl  http://localhost:8080/debug/orders/9090
  com.example.orders.OrderNotFoundException: Order not found: 9090
      at com.example.orders.DebugController.getOrder(DebugController.java:33) [trace=7e6cd1283f769a037fa424f003115968 span=80824c807fee5570 op=getOrder
  layer=controller component=orders]
      at java.base/jdk.internal.reflect.DirectMethodHandleAccessor.invoke(DirectMethodHandleAccessor.java:104)
      at java.base/java.lang.reflect.Method.invoke(Method.java:565)
      at java.base/jdk.internal.reflect.DirectMethodHandleAccessor.invoke(DirectMethodHandleAccessor.java:104)
      at java.base/java.lang.reflect.Method.invoke(Method.java:565)
    ...
    at com.example.orders.DecoratingContextFilter.doFilter(DecoratingContextFilter.java:60)
        [trace=a1b2c3... span=7f8a9b... service=order-svc op=GET /debug/thread-dump layer=filter component=http]
    ...
```

Two frames are decorated with distinct spans sharing the same trace ID — the controller handler and the servlet filter — each with their own metadata. Every other frame is untouched.

## Prerequisites

### 1. Build the custom OpenJDK

This demo requires a custom-built JDK with the stack trace decorating context feature. It will not work on a standard JDK.

**Clone the fork:**

```bash
git clone git@github.com:gregcaban/jdk.git custom-jdk
cd custom-jdk
git checkout feature/otel-decorator
```

**Build it:**

```bash
bash configure
make images
```

The built JDK will be at `build/<platform>/images/jdk/` (e.g., `build/macosx-x86_64-server-release/jdk/` on macOS Intel, or `build/macosx-aarch64-server-release/jdk/` on Apple Silicon).

Verify:

```bash
./build/*/images/jdk/bin/java -version
```

You should see `openjdk version "27-internal"` or similar.

> For detailed build prerequisites (Xcode, autoconf, etc.), see `doc/building.md` in the JDK source tree.

### 2. Standard JDK for Gradle

You also need a standard JDK 17+ installed for Gradle itself. The custom JDK is only used for compiling and running the application.

## Setup

```bash
cp gradle.properties.example gradle.properties
```

Edit `gradle.properties` to point to your custom JDK build:

```properties
org.gradle.java.installations.paths=/path/to/custom-jdk/build/macosx-aarch64-server-release/jdk
```

## Running

```bash
./gradlew bootRun
```

The app starts on `http://localhost:8080`.

## Demo endpoints

### Debug endpoints (return stack traces as plain text)

```bash
# Stack trace snapshot — shows both filter and controller spans
curl http://localhost:8080/debug/thread-dump

# Trigger a validation error — rich context on the exception trace
curl -X POST http://localhost:8080/debug/orders \
  -H "Content-Type: application/json" \
  -d '{"item": ""}'

# Trigger a not-found error
curl http://localhost:8080/debug/orders/999

# Virtual thread — context survives yield points and carrier migration
curl http://localhost:8080/debug/vthread-dump

# Virtual thread fan-out — the scenario that breaks OTEL
# Fans out item enrichment across 3 virtual threads; one fails with
# a decorated stack trace showing trace ID, span, item, and thread name
curl http://localhost:8080/debug/vthread-fanout
```

### Normal REST API (no stack traces in output)

```bash
curl -X POST http://localhost:8080/api/orders \
  -H "Content-Type: application/json" \
  -d '{"item": "widget"}'

curl http://localhost:8080/api/orders/1
curl http://localhost:8080/api/orders
```

## How it works

See [docs/architecture.md](docs/architecture.md) for the full technical walkthrough, including how the annotation-driven API works, how it mimics OpenTelemetry's `@WithSpan`, and how the JVM-level plumbing connects everything together.

### Quick summary

The system has three layers:

1. **JVM layer** (custom OpenJDK) — `Thread` holds a linked list of `StackTraceDecoratingContext` objects. When an exception is created, `fill_in_stack_trace` transfers the list to the `Throwable`. When stack trace elements are filled in, each context's target `Method` is compared against each frame's `Method*`; matches get their metadata attached.

2. **Framework layer** (this app) — A Spring AOP `@Aspect` intercepts methods annotated with `@DecorateStackTrace`, resolves the `java.lang.reflect.Method`, builds a metadata map, and pushes a `StackTraceDecoratingContext` onto the current thread. For servlet filters (which AOP can't intercept), the same push is done manually.

3. **Rendering layer** — At startup, a global `StackTraceDecoratingContextRenderer` is registered. When `StackTraceElement.toString()` runs, it calls the renderer on the metadata object and appends the result in `[brackets]`.
