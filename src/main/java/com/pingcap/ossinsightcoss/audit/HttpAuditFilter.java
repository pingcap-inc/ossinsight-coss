package com.pingcap.ossinsightcoss.audit;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;

import java.io.IOException;
import java.util.Set;
import java.util.regex.Pattern;

@Component
public class HttpAuditFilter extends OncePerRequestFilter {
    public static final String OPERATOR_ATTRIBUTE = HttpAuditFilter.class.getName() + ".operator";
    private static final Logger AUDIT = LoggerFactory.getLogger("coss.audit");
    private static final Set<String> METHODS = Set.of("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "TRACE", "OPTIONS");
    private static final Pattern IP_ADDRESS = Pattern.compile("[0-9a-fA-F:.]{1,45}");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        boolean returned = false;
        try {
            chain.doFilter(request, response);
            returned = true;
        } finally {
            // If an exception escapes the servlet, the container processes the error after this filter returns.
            int status = returned || response.isCommitted() ? response.getStatus() : HttpServletResponse.SC_INTERNAL_SERVER_ERROR;
            String peer = request.getRemoteAddr();
            String actor = Boolean.TRUE.equals(request.getAttribute(OPERATOR_ATTRIBUTE)) ? "operator" : "anonymous";
            AUDIT.info("event=http_access method={} route={} peer={} actor={} status={}",
                    METHODS.contains(request.getMethod()) ? request.getMethod() : "OTHER", route(request),
                    peer != null && IP_ADDRESS.matcher(peer).matches() ? peer : "unknown", actor, status);
        }
    }

    private String route(HttpServletRequest request) {
        if (request.getAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE) instanceof HandlerMethod) {
            Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
            if (pattern != null) {
                return pattern.toString();
            }
        }
        // Retain rejected requests to the administrative endpoint without logging arbitrary paths.
        return (request.getContextPath() + "/manually").equals(request.getRequestURI()) ? "/manually" : "unmatched";
    }
}
