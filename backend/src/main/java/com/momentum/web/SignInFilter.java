package com.momentum.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** Everything except /health and /auth/* needs a signed-in, allowed Google account. */
@Component
public class SignInFilter extends OncePerRequestFilter {

    private final Auth auth;

    public SignInFilter(Auth auth) {
        this.auth = auth;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if ("OPTIONS".equals(request.getMethod()) || auth.isAuthorized(request)) {
            chain.doFilter(request, response);
            return;
        }
        String path = request.getRequestURI();
        if (path.startsWith("/api/")) {
            response.setStatus(401);
            response.setContentType("application/json");
            response.getWriter().write("{\"detail\":\"Not signed in\"}");
            return;
        }
        String target = path + (request.getQueryString() != null ? "?" + request.getQueryString() : "");
        response.sendRedirect("/auth/login?next=" + URLEncoder.encode(target, StandardCharsets.UTF_8));
    }
}
