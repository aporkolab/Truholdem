package com.truholdem.filter;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.truholdem.config.RateLimitConfig.Limit;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.HandlerExceptionResolver;

import java.io.IOException;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Limits the requests of a client: a logged in user, or an address for everybody else. It runs
 * after the security filters, so that the user is known.
 */
@Component
@Order(1)
@ConditionalOnProperty(name = "rate-limit.enabled", havingValue = "true", matchIfMissing = true)
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);
    private static final Set<String> LOGIN_PATHS = Set.of("/auth/login", "/auth/register", "/auth/change-password");
    private static final Set<String> GAME_CREATION_PATHS = Set.of("/v1/poker/game/start", "/v1/tournaments");

    private final HandlerExceptionResolver exceptionResolver;

    /** A full bucket is the same as no bucket, so an entry can go once its minute has passed. */
    private final Cache<String, Bucket> buckets = Caffeine.newBuilder()
            .maximumSize(100_000)
            .expireAfterAccess(Duration.ofMinutes(2))
            .build();

    public RateLimitFilter(@Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver) {
        this.exceptionResolver = exceptionResolver;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getServletPath();
        return path.startsWith("/actuator") || path.startsWith("/swagger-ui") || path.startsWith("/v3/api-docs");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Limit limit = limitFor(request);
        String client = request.getRemoteUser() != null
                ? "user:" + request.getRemoteUser()
                : "address:" + request.getRemoteAddr();
        ConsumptionProbe probe = buckets.get(limit + ":" + client, _ -> limit.newBucket())
                .tryConsumeAndReturnRemaining(1);

        if (probe.isConsumed()) {
            response.setHeader("X-Rate-Limit-Remaining", String.valueOf(probe.getRemainingTokens()));
            chain.doFilter(request, response);
            return;
        }

        log.warn("{} limit exceeded: {} {}", limit, request.getMethod(), request.getRequestURI());
        long seconds = TimeUnit.NANOSECONDS.toSeconds(probe.getNanosToWaitForRefill()) + 1;
        response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(seconds));
        exceptionResolver.resolveException(request, response, null,
                new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                        "Too many requests, please try again in " + seconds + " s"));
    }

    private static Limit limitFor(HttpServletRequest request) {
        if ("POST".equals(request.getMethod())) {
            if (LOGIN_PATHS.contains(request.getServletPath())) {
                return Limit.LOGIN;
            }
            if (GAME_CREATION_PATHS.contains(request.getServletPath())) {
                return Limit.GAME_CREATION;
            }
        }
        return Limit.STANDARD;
    }
}
