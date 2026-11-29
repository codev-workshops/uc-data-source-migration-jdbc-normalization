package com.workshop.loanservice.web;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Gives every request an id: the caller's {@code X-Request-Id} if it is a safe token, otherwise a new UUID.
 * The id is echoed in the response header, put in the SLF4J MDC as {@code requestId} and added to JSON
 * error bodies. It also runs on the error dispatch, so failures thrown before a controller keep the same id.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Request-Id";
    public static final String MDC_KEY = "requestId";
    public static final String ATTRIBUTE = RequestIdFilter.class.getName() + ".requestId";

    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9._:-]{1,64}");

    private static final Logger log = LoggerFactory.getLogger(RequestIdFilter.class);

    public static String currentRequestId() {
        return MDC.get(MDC_KEY);
    }

    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String requestId = request.getAttribute(ATTRIBUTE) instanceof String existing ? existing : newId(request);
        request.setAttribute(ATTRIBUTE, requestId);
        MDC.put(MDC_KEY, requestId);
        response.setHeader(HEADER, requestId);
        boolean logRequest = request.getDispatcherType() == DispatcherType.REQUEST
                && !request.getRequestURI().startsWith("/actuator");
        long start = System.nanoTime();
        try {
            chain.doFilter(request, response);
            if (logRequest) {
                log.info("{} {} -> {} in {} ms", request.getMethod(), request.getRequestURI(), response.getStatus(),
                        elapsedMillis(start));
            }
        } catch (IOException | ServletException | RuntimeException e) {
            if (logRequest) {
                log.error("{} {} failed before a response was written, in {} ms", request.getMethod(),
                        request.getRequestURI(), elapsedMillis(start), e);
            }
            throw e;
        } finally {
            MDC.remove(MDC_KEY);
        }
    }

    private static String newId(HttpServletRequest request) {
        String incoming = request.getHeader(HEADER);
        return incoming != null && SAFE_ID.matcher(incoming).matches() ? incoming : UUID.randomUUID().toString();
    }

    private static long elapsedMillis(long start) {
        return (System.nanoTime() - start) / 1_000_000;
    }
}
