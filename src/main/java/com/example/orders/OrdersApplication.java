package com.example.orders;

import java.util.Map;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class OrdersApplication {
    public static void main(String[] args) {
        // Register JVM-global renderer once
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

        SpringApplication.run(OrdersApplication.class, args);
    }
}
