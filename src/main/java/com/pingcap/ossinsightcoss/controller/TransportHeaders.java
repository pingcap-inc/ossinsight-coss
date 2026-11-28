package com.pingcap.ossinsightcoss.controller;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import org.springframework.web.util.ContentCachingResponseWrapper;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.Set;

@Component
public final class TransportHeaders extends OncePerRequestFilter {
    private static final Set<String> EXPORTS = Set.of("/coss/all", "/daily/csv", "/monthly/csv");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        response.setHeader("X-Content-Type-Options", "nosniff");
        if (request.isSecure()) {
            response.setHeader("Strict-Transport-Security", "max-age=31536000");
        }
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (!"GET".equals(request.getMethod()) || !EXPORTS.contains(path)) {
            chain.doFilter(request, response);
            return;
        }
        // These three handlers cap each page at 1,000 rows.
        var page = new ContentCachingResponseWrapper(response);
        chain.doFilter(request, page);
        if (page.getStatus() == HttpServletResponse.SC_OK) {
            try {
                var hash = MessageDigest.getInstance("SHA-256");
                byte[] digest = hash.digest(page.getContentAsByteArray());
                page.setHeader("Content-Digest", "sha-256=:" + Base64.getEncoder().encodeToString(digest) + ":");
                page.setHeader("Cache-Control", "no-transform");
            } catch (NoSuchAlgorithmException impossible) {
                throw new ServletException("SHA-256 is unavailable", impossible);
            }
        }
        page.copyBodyToResponse();
    }
}
