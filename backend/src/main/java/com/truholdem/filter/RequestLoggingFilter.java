package com.truholdem.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.slf4j.event.Level;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Logs every request with a correlation id. The id comes from the {@code X-Correlation-ID} header
 * or is generated, appears in every log line of the request and goes back in the response.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestLoggingFilter extends OncePerRequestFilter {

    public static final String CORRELATION_ID_HEADER = "X-Correlation-ID";
    public static final String CORRELATION_ID_KEY = "correlationId";

    private static final Logger log = LoggerFactory.getLogger(RequestLoggingFilter.class);
    /** Anything else could forge log lines. */
    private static final Pattern ACCEPTED_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");
    private static final long SLOW_REQUEST_MS = 1000;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return request.getServletPath().startsWith("/actuator");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String correlationId = correlationId(request);
        long start = System.nanoTime();
        MDC.put(CORRELATION_ID_KEY, correlationId);
        response.setHeader(CORRELATION_ID_HEADER, correlationId);
        try {
            chain.doFilter(request, response);
        } finally {
            long durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            // Neither the query string nor the body: both can hold personal data
            log.atLevel(durationMs > SLOW_REQUEST_MS ? Level.WARN : Level.INFO)
                    .log("{} {} -> {} in {} ms",
                            request.getMethod(), request.getRequestURI(), response.getStatus(), durationMs);
            MDC.remove(CORRELATION_ID_KEY);
        }
    }

    private static String correlationId(HttpServletRequest request) {
        String received = request.getHeader(CORRELATION_ID_HEADER);
        return received != null && ACCEPTED_ID.matcher(received).matches()
                ? received
                : UUID.randomUUID().toString();
    }
}
