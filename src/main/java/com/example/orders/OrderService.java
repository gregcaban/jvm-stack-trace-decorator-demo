package com.example.orders;

import java.util.Map;

public class OrderService {

    public void validate(Map<String, Object> order) {
        Object item = order.get("item");
        if (item == null || item.toString().isBlank()) {
            throw new IllegalArgumentException("Order item must not be blank");
        }
    }
}
