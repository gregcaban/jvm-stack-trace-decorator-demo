package com.example.orders;

import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

@Component
public class DecoratingContextFilter implements Filter {

    private static final Method DO_FILTER_METHOD;
    private static final ThreadLocal<String> CURRENT_TRACE_ID = new ThreadLocal<>();

    static {
        try {
            DO_FILTER_METHOD = DecoratingContextFilter.class.getMethod(
                    "doFilter", ServletRequest.class, ServletResponse.class, FilterChain.class);
        } catch (NoSuchMethodException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    /** Returns the trace ID for the current request, for child spans to reuse. */
    static String currentTraceId() {
        return CURRENT_TRACE_ID.get();
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        HttpServletRequest req = (HttpServletRequest) request;

        String traceId = randomHex(16);
        CURRENT_TRACE_ID.set(traceId);

        // Root span — the servlet filter
        Map<String, String> metadata = new LinkedHashMap<>();
        metadata.put("trace", traceId);
        metadata.put("span", randomHex(8));
        metadata.put("service", "order-svc");
        metadata.put("op", req.getMethod() + " " + req.getRequestURI());

        Thread.currentThread().pushDecoratingContext(
                new StackTraceDecoratingContext(DO_FILTER_METHOD, metadata));

        try {
            chain.doFilter(request, response);
        } finally {
            Thread.currentThread().takeDecoratingContext();
            CURRENT_TRACE_ID.remove();
        }
    }

    static String randomHex(int bytes) {
        byte[] buf = new byte[bytes];
        ThreadLocalRandom.current().nextBytes(buf);
        StringBuilder sb = new StringBuilder(bytes * 2);
        for (byte b : buf) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}
