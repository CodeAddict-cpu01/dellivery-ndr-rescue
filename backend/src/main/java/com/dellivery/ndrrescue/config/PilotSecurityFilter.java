package com.dellivery.ndrrescue.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;

@Component
public class PilotSecurityFilter extends OncePerRequestFilter {
    private final boolean localTestsEnabled;
    public PilotSecurityFilter(@Value("${tms.test-enabled:false}") boolean localTestsEnabled) {
        this.localTestsEnabled=localTestsEnabled;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)
            throws ServletException,IOException {
        String path=request.getRequestURI().substring(request.getContextPath().length());
        response.setHeader("X-Content-Type-Options","nosniff");
        response.setHeader("X-Frame-Options","DENY");
        response.setHeader("Referrer-Policy","no-referrer");
        if(path.startsWith("/api/")||path.equals("/chat.html")||path.equals("/index.html")) {
            response.setHeader("Cache-Control","no-store");
        }
        // Local developer test routes must never be accidentally published.
        // Mandatory evaluator endpoints have a separate eval.enabled flag.
        if(!localTestsEnabled&&(path.equals("/api/test")||path.startsWith("/api/test/"))) {
            response.setStatus(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        chain.doFilter(request,response);
    }
}