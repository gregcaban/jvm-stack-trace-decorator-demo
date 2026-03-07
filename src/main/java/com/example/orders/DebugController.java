package com.example.orders;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;

import java.io.PrintWriter;
import java.io.StringWriter;

@RestController
@RequestMapping("/debug")
public class DebugController {

    private final OrderService orderService = new OrderService();

    @PostMapping(value = "/orders", produces = MediaType.TEXT_PLAIN_VALUE)
    public String createOrder(@RequestBody java.util.Map<String, Object> body) {
        try {
            orderService.validate(body);
            return "Validation passed — no stack trace to show.\n";
        } catch (Exception e) {
            return stackTraceToString(e);
        }
    }

    @GetMapping(value = "/orders/{id}", produces = MediaType.TEXT_PLAIN_VALUE)
    public String getOrder(@PathVariable long id) {
        try {
            throw new OrderNotFoundException("Order not found: " + id);
        } catch (Exception e) {
            return stackTraceToString(e);
        }
    }

    @GetMapping(value = "/thread-dump", produces = MediaType.TEXT_PLAIN_VALUE)
    public String threadDump() {
        StringWriter sw = new StringWriter();
        new Exception("Stack trace snapshot").printStackTrace(new PrintWriter(sw));
        return sw.toString();
    }

    private String stackTraceToString(Exception e) {
        StringWriter sw = new StringWriter();
        e.printStackTrace(new PrintWriter(sw));
        return sw.toString();
    }
}
