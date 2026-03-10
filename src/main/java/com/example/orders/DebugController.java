package com.example.orders;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/debug")
public class DebugController {

    private static final Method THREAD_DUMP_METHOD;
    private static final Method GET_ORDER_METHOD;
    private static final Method CREATE_ORDER_METHOD;

    static {
        try {
            THREAD_DUMP_METHOD = DebugController.class.getDeclaredMethod("threadDump");
            GET_ORDER_METHOD = DebugController.class.getDeclaredMethod("getOrder", long.class);
            CREATE_ORDER_METHOD = DebugController.class.getDeclaredMethod("createOrder", Map.class);
        } catch (NoSuchMethodException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private final OrderService orderService = new OrderService();

    @PostMapping(value = "/orders", produces = MediaType.TEXT_PLAIN_VALUE)
    public String createOrder(@RequestBody Map<String, Object> body) {
        pushControllerSpan(CREATE_ORDER_METHOD, "createOrder");
        try {
            orderService.validate(body);
            return "Validation passed — no stack trace to show.\n";
        } catch (Exception e) {
            return stackTraceToString(e);
        }
    }

    @GetMapping(value = "/orders/{id}", produces = MediaType.TEXT_PLAIN_VALUE)
    public String getOrder(@PathVariable long id) {
        pushControllerSpan(GET_ORDER_METHOD, "getOrder");
        try {
            throw new OrderNotFoundException("Order not found: " + id);
        } catch (Exception e) {
            return stackTraceToString(e);
        }
    }

    @GetMapping(value = "/thread-dump", produces = MediaType.TEXT_PLAIN_VALUE)
    public String threadDump() {
        pushControllerSpan(THREAD_DUMP_METHOD, "threadDump");
        StringWriter sw = new StringWriter();
        new Exception("Stack trace snapshot").printStackTrace(new PrintWriter(sw));
        return sw.toString();
    }

    /** Push a child span targeting the controller handler method. */
    private void pushControllerSpan(Method method, String operationName) {
        Map<String, String> metadata = new LinkedHashMap<>();
        metadata.put("trace", DecoratingContextFilter.currentTraceId());
        metadata.put("span", DecoratingContextFilter.randomHex(8));
        metadata.put("op", operationName);

        Thread.currentThread().pushDecoratingContext(
                new StackTraceDecoratingContext(method, metadata));
    }

    private String stackTraceToString(Exception e) {
        StringWriter sw = new StringWriter();
        e.printStackTrace(new PrintWriter(sw));
        return sw.toString();
    }
}
