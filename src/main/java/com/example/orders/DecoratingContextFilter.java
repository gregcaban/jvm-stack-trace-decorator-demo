package com.example.orders;

import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;
import java.io.IOException;

@Component
public class DecoratingContextFilter implements Filter {

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        HttpServletRequest req = (HttpServletRequest) request;
        String context = req.getMethod() + " " + req.getRequestURI();
        Thread.currentThread().setDecoratingContext(context);
        try {
            chain.doFilter(request, response);
        } finally {
            Thread.currentThread().setDecoratingContext(null);
        }
    }
}
