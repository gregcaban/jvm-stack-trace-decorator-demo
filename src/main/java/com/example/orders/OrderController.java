package com.example.orders;

import org.springframework.web.bind.annotation.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final AtomicLong idGen = new AtomicLong(1);
    private final Map<Long, Map<String, Object>> orders = new ConcurrentHashMap<>();
    private final OrderService orderService = new OrderService();

    @PostMapping
    public Map<String, Object> createOrder(@RequestBody Map<String, Object> body) {
        long id = idGen.getAndIncrement();
        Map<String, Object> order = new LinkedHashMap<>();
        order.put("id", id);
        order.put("item", body.get("item"));
        order.put("status", "CREATED");
        orders.put(id, order);
        orderService.validate(order);
        return order;
    }

    @GetMapping("/{id}")
    public Map<String, Object> getOrder(@PathVariable long id) {
        Map<String, Object> order = orders.get(id);
        if (order == null) {
            throw new OrderNotFoundException("Order not found: " + id);
        }
        return order;
    }

    @GetMapping
    public Collection<Map<String, Object>> listOrders() {
        return orders.values();
    }
}
