# JVM Stack Trace Decorator Demo

A Spring Boot demo app that showcases the `Thread.setDecoratingContext()` API — a custom OpenJDK feature that annotates JVM stack traces with runtime context (e.g., the HTTP method and URI of the current request).

This repo is the companion demo for the blog series [Decorating JVM Stack Traces for Fun and Profit](https://gregcaban.github.io/blog/jvm-stack-decorator). It requires a [custom OpenJDK fork](https://github.com/gregcaban/jdk) with the stack trace decorating context feature.

| Branch | Blog Post |
|--------|-----------|
| [`feature/simplest-decorator`](https://github.com/gregcaban/jvm-stack-trace-decorator-demo/tree/feature/simplest-decorator) | [Part 2 — The Simplest Decorator](https://gregcaban.github.io/blog/jvm-stack-decorator-part-2) |
| [`feature/otel-decorator`](https://github.com/gregcaban/jvm-stack-trace-decorator-demo/tree/feature/otel-decorator) | [Part 3 — OTel-like Annotation](https://gregcaban.github.io/blog/jvm-stack-decorator-part-3) |


## How it works

A servlet filter (`DecoratingContextFilter`) calls `Thread.currentThread().setDecoratingContext(context)` with the HTTP method and request URI on every incoming request. When an exception is thrown, the JVM includes this context in the stack trace output.

## Prerequisites

This project requires a **custom-built OpenJDK (Java 27-internal)** with the decorating context feature. A standard JDK will not work.

You also need a standard JDK installed (e.g., JDK 17+) for Gradle itself — the custom JDK is only used for compiling and running the application.

## Setup

Copy the example properties file and point it to your custom JDK build:

```bash
cp gradle.properties.example gradle.properties
```

Then edit `gradle.properties` to set the path to your custom JDK:

```properties
org.gradle.java.installations.paths=/path/to/custom-jdk
```

## Running the app

```bash
./gradlew bootRun
```

The app starts on `http://localhost:8080`.

## API

### Create an order

```bash
curl -X POST http://localhost:8080/api/orders \
  -H "Content-Type: application/json" \
  -d '{"item": "widget"}'
```

### Get an order

```bash
curl http://localhost:8080/api/orders/1
```

### List all orders

```bash
curl http://localhost:8080/api/orders
```

## Debug endpoints

The `/debug` endpoints return stack traces directly in the response, so you can see the decorating context in action.

### Thread dump

```bash
curl http://localhost:8080/debug/thread-dump
```

### Trigger a validation error

```bash
curl -X POST http://localhost:8080/debug/orders \
  -H "Content-Type: application/json" \
  -d '{"item": ""}'
```

### Trigger a not-found error

```bash
curl http://localhost:8080/debug/orders/999
```

## Example output

Notice the `[GET /debug/thread-dump]` context appended to every stack frame — this is the decorating context set by the servlet filter:

```
$ curl http://localhost:8080/debug/thread-dump

java.lang.Exception: Stack trace snapshot
    at com.example.orders.DebugController.threadDump(DebugController.java:37) [GET /debug/thread-dump]
    at java.base/jdk.internal.reflect.DirectMethodHandleAccessor.invoke(DirectMethodHandleAccessor.java:104) [GET /debug/thread-dump]
    at java.base/java.lang.reflect.Method.invoke(Method.java:565) [GET /debug/thread-dump]
    at org.springframework.web.method.support.InvocableHandlerMethod.doInvoke(InvocableHandlerMethod.java:257) [GET /debug/thread-dump]
    at org.springframework.web.method.support.InvocableHandlerMethod.invokeForRequest(InvocableHandlerMethod.java:190) [GET /debug/thread-dump]
    at org.springframework.web.servlet.mvc.method.annotation.ServletInvocableHandlerMethod.invokeAndHandle(ServletInvocableHandlerMethod.java:118) [GET /debug/thread-dump]
    at org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter.invokeHandlerMethod(RequestMappingHandlerAdapter.java:986) [GET /debug/thread-dump]
    at org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter.handleInternal(RequestMappingHandlerAdapter.java:891) [GET /debug/thread-dump]
    at org.springframework.web.servlet.mvc.method.AbstractHandlerMethodAdapter.handle(AbstractHandlerMethodAdapter.java:87) [GET /debug/thread-dump]
    at org.springframework.web.servlet.DispatcherServlet.doDispatch(DispatcherServlet.java:1088) [GET /debug/thread-dump]
    at org.springframework.web.servlet.DispatcherServlet.doService(DispatcherServlet.java:978) [GET /debug/thread-dump]
    at org.springframework.web.servlet.FrameworkServlet.processRequest(FrameworkServlet.java:1014) [GET /debug/thread-dump]
    at org.springframework.web.servlet.FrameworkServlet.doGet(FrameworkServlet.java:903) [GET /debug/thread-dump]
    at jakarta.servlet.http.HttpServlet.service(HttpServlet.java:564) [GET /debug/thread-dump]
    at org.springframework.web.servlet.FrameworkServlet.service(FrameworkServlet.java:885) [GET /debug/thread-dump]
    at jakarta.servlet.http.HttpServlet.service(HttpServlet.java:658) [GET /debug/thread-dump]
    at org.apache.catalina.core.ApplicationFilterChain.internalDoFilter(ApplicationFilterChain.java:195) [GET /debug/thread-dump]
    at org.apache.catalina.core.ApplicationFilterChain.doFilter(ApplicationFilterChain.java:140) [GET /debug/thread-dump]
    ...
    at java.base/java.lang.Thread.run(Thread.java:1530) [GET /debug/thread-dump]
```
