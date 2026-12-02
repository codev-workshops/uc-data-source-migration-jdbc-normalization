package com.workshop.loanservice.migration.admin;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Set;

/**
 * A2/A3: {@code /admin/**} only on the admin port and {@code /api/**} never there (404); every admin POST needs
 * the admin page's {@code Origin} and the startup token (403, audited).
 */
public class AdminPortFilter extends OncePerRequestFilter {

    private final AdminConnectorConfig connector;
    private final AdminToken token;
    private final AdminAudit audit;

    public AdminPortFilter(AdminConnectorConfig connector, AdminToken token, AdminAudit audit) {
        this.connector = connector;
        this.token = token;
        this.audit = audit;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        boolean adminPort = request.getLocalPort() == connector.port();
        boolean adminPath = request.getRequestURI().startsWith("/admin/");
        if (adminPort != adminPath) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        if (adminPath && "POST".equals(request.getMethod())) {
            Set<String> origins = Set.of("http://127.0.0.1:" + connector.port(), "http://localhost:" + connector.port());
            String origin = request.getHeader("Origin");
            if (origin == null || !origins.contains(origin) || !token.matches(request.getParameter("token"))) {
                audit.record("REJECTED " + request.getRequestURI(), null, null, request.getRemoteAddr(),
                        "403 origin=" + origin + " token=" + (request.getParameter("token") == null ? "missing" : "wrong"));
                response.sendError(HttpServletResponse.SC_FORBIDDEN);
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
