# JVM Stack Trace Decorator Demo

A Spring Boot demo app that showcases a custom OpenJDK feature that annotates JVM stack traces with runtime context (e.g., the HTTP method and URI of the current request).

This repo is the companion demo for the blog series [Decorating JVM Stack Traces for Fun and Profit](https://gregcaban.github.io/blog/jvm-stack-decorator). It requires a [custom OpenJDK fork](https://github.com/gregcaban/jdk) with the stack trace decorating context feature.

| Branch | Blog Post |
|--------|-----------|
| [`feature/simplest-decorator`](https://github.com/gregcaban/jvm-stack-trace-decorator-demo/tree/feature/simplest-decorator) | [Part 2 — The Simplest Decorator](https://gregcaban.github.io/blog/jvm-stack-decorator-part-2) |
| [`feature/otel-decorator`](https://github.com/gregcaban/jvm-stack-trace-decorator-demo/tree/feature/otel-decorator) | [Part 3 — OTel-like Annotation](https://gregcaban.github.io/blog/jvm-stack-decorator-part-3) |
