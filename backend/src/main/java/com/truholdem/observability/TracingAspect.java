package com.truholdem.observability;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Scope;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.UUID;

/**
 * Adds a span for every call of a service, inside the span the HTTP instrumentation opened.
 */
@Aspect
@Component
@Order(1)
@ConditionalOnProperty(name = "otel.sdk.disabled", havingValue = "false", matchIfMissing = true)
public class TracingAspect {

    private final Tracer tracer;

    public TracingAspect(Tracer tracer) {
        this.tracer = tracer;
    }

    @Around("execution(public * com.truholdem.service.*Service.*(..))"
            + " && !within(com.truholdem.service.GameMetricsService)")
    public Object traceServiceCall(ProceedingJoinPoint joinPoint) throws Throwable {
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        String operation = signature.getDeclaringType().getSimpleName() + "." + signature.getName();
        Span span = tracer.spanBuilder(operation).startSpan();
        addIds(span, signature.getParameterNames(), joinPoint.getArgs());

        try (Scope _ = span.makeCurrent()) {
            return joinPoint.proceed();
        } catch (Throwable e) {
            span.setStatus(StatusCode.ERROR);
            span.recordException(e);
            throw e;
        } finally {
            span.end();
        }
    }

    /** Only ids: names and e-mail addresses don't belong in a trace. */
    private static void addIds(Span span, String[] names, Object[] values) {
        for (int i = 0; names != null && i < names.length; i++) {
            if (values[i] instanceof UUID id && names[i].endsWith("Id")) {
                String entity = names[i].substring(0, names[i].length() - 2).toLowerCase(Locale.ROOT);
                span.setAttribute(entity + ".id", id.toString());
            }
        }
    }
}
