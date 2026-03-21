package com.example.orders;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.*;

@RestController
@RequestMapping("/debug")
public class DebugController {

    private final OrderService orderService = new OrderService();

    @DecorateStackTrace(value = "createOrder", properties = {"layer", "controller", "component", "orders"})
    @PostMapping(value = "/orders", produces = MediaType.TEXT_PLAIN_VALUE)
    public String createOrder(@RequestBody Map<String, Object> body) {
        try {
            orderService.validate(body);
            return "Validation passed — no stack trace to show.\n";
        } catch (Exception e) {
            return stackTraceToString(e);
        }
    }

    @DecorateStackTrace(value = "getOrder", properties = {"layer", "controller", "component", "orders"})
    @GetMapping(value = "/orders/{id}", produces = MediaType.TEXT_PLAIN_VALUE)
    public String getOrder(@PathVariable long id) {
        try {
            throw new OrderNotFoundException("Order not found: " + id);
        } catch (Exception e) {
            return stackTraceToString(e);
        }
    }

    @DecorateStackTrace(properties = {"layer", "controller", "component", "debug"})
    @GetMapping(value = "/thread-dump", produces = MediaType.TEXT_PLAIN_VALUE)
    public String threadDump() {
        StringWriter sw = new StringWriter();
        new Exception("Stack trace snapshot").printStackTrace(new PrintWriter(sw));
        return sw.toString();
    }

    /**
     * Runs work on a virtual thread to demonstrate that decorating
     * contexts work correctly across the virtual thread boundary
     * and survive yield points (Thread.sleep triggers unmount/remount).
     */
    @GetMapping(value = "/vthread-dump", produces = MediaType.TEXT_PLAIN_VALUE)
    public String vthreadDump() throws Exception {
        CompletableFuture<String> result = new CompletableFuture<>();

        Thread.ofVirtual().name("order-processor").start(() -> {
            try {
                Method thisMethod = DebugController.class.getDeclaredMethod("processOnVirtualThread");

                Map<String, String> metadata = new LinkedHashMap<>();
                metadata.put("trace", DecoratingContextFilter.currentTraceId());
                metadata.put("span", DecoratingContextFilter.randomHex(8));
                metadata.put("op", "processOrder");
                metadata.put("thread.virtual", "true");
                metadata.put("thread.name", Thread.currentThread().getName());

                Thread.currentThread().pushDecoratingContext(
                        new StackTraceDecoratingContext(thisMethod, metadata));

                // Yield point — the virtual thread unmounts from its carrier.
                // When it resumes (possibly on a different carrier thread),
                // the decorating context is still on the virtual thread object.
                Thread.sleep(10);

                processOnVirtualThread();
            } catch (Exception e) {
                result.complete(stackTraceToString(e));
            }
        });

        return result.get();
    }

    /**
     * Simulates async order processing that fails — called from a virtual thread.
     */
    void processOnVirtualThread() {
        validateInventory();
    }

    private void validateInventory() {
        throw new IllegalStateException("Insufficient inventory for item SKU-42");
    }

    // ---- Virtual thread fan-out demo ----
    //
    // This is the scenario that breaks OTEL's ThreadLocal-based context.
    // Thread.ofVirtual().start() does NOT propagate OTEL Context:
    //   https://github.com/open-telemetry/opentelemetry-java-instrumentation/issues/11950
    //   (closed as "not planned")
    //
    // With decorating contexts, each virtual thread pushes onto its own
    // Thread object — no propagation needed, survives yield points.

    private static final Method ENRICH_ITEM_METHOD;
    static {
        try {
            ENRICH_ITEM_METHOD = DebugController.class.getDeclaredMethod(
                    "enrichItem", String.class);
        } catch (NoSuchMethodException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    /**
     * Fans out order enrichment across virtual threads — one per item.
     * Each virtual thread gets its own span (sharing the parent trace ID).
     * SKU-FRAUD triggers a fraud check failure whose exception propagates
     * back to this (main) thread via Future.get() / ExecutionException.
     *
     * The key point: the decorating context was captured with the backtrace
     * at throw-time on the virtual thread, so the stack trace is still
     * fully decorated even though we print it here on a different thread.
     *
     * With OTEL's current ThreadLocal approach, the child virtual threads
     * would have EMPTY context — no trace ID, no span, no correlation
     * to the parent HTTP request.
     */
    @GetMapping(value = "/vthread-fanout", produces = MediaType.TEXT_PLAIN_VALUE)
    public String vthreadFanout() throws Exception {
        String traceId = DecoratingContextFilter.currentTraceId();
        String[] items = {"SKU-100", "SKU-200", "SKU-FRAUD"};
        var results = new ConcurrentHashMap<String, String>();

        try (var executor = Executors.newThreadPerTaskExecutor(
                Thread.ofVirtual().name("enrichment-", 0).factory())) {
            var futures = new LinkedHashMap<String, Future<?>>();
            for (String item : items) {
                futures.put(item, executor.submit(() -> {
                    Map<String, String> metadata = new LinkedHashMap<>();
                    metadata.put("trace", traceId);
                    metadata.put("span", DecoratingContextFilter.randomHex(8));
                    metadata.put("op", "enrichItem");
                    metadata.put("item", item);
                    metadata.put("thread", Thread.currentThread().getName());

                    Thread.currentThread().pushDecoratingContext(
                            new StackTraceDecoratingContext(ENRICH_ITEM_METHOD, metadata));

                    // Yield point — virtual thread may migrate to a different carrier
                    Thread.sleep(5);

                    enrichItem(item);
                    return item;
                }));
            }
            for (var entry : futures.entrySet()) {
                try {
                    entry.getValue().get();
                    results.put(entry.getKey(), "OK");
                } catch (ExecutionException e) {
                    // The exception was thrown on a virtual thread, but we catch
                    // it here on the main thread.  The decorating context was
                    // captured with the backtrace at throw-time, so the stack
                    // trace is still decorated — that's the whole point.
                    Throwable cause = e.getCause();
                    results.put(entry.getKey(), stackTraceToString((Exception) cause));
                }
            }
        }

        StringBuilder sb = new StringBuilder();
        sb.append("Parallel enrichment of ").append(items.length)
          .append(" items (trace=").append(traceId).append(")\n\n");
        for (String item : items) {
            sb.append("--- ").append(item).append(" ---\n");
            sb.append(results.get(item)).append("\n\n");
        }
        return sb.toString();
    }

    /**
     * Enriches a single item — called on a virtual thread.
     * SKU-FRAUD triggers a fraud check failure.
     */
    void enrichItem(String sku) {
        if (sku.startsWith("SKU-FRAUD")) {
            runFraudCheck(sku);
        }
        // Other items pass enrichment silently
    }

    private void runFraudCheck(String sku) {
        double score = 0.95;
        if (score > 0.80) {
            throw new IllegalStateException(
                    "Fraud score " + score + " exceeds threshold 0.80 for " + sku);
        }
    }

    private String stackTraceToString(Exception e) {
        StringWriter sw = new StringWriter();
        e.printStackTrace(new PrintWriter(sw));
        return sw.toString();
    }
}
