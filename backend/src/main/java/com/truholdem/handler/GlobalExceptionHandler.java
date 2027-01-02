package com.truholdem.handler;

import com.truholdem.domain.exception.GameDomainException;
import com.truholdem.domain.exception.GameStateException;
import com.truholdem.domain.exception.InvalidActionException;
import com.truholdem.domain.exception.PlayerNotFoundException;
import com.truholdem.dto.ErrorResponse;
import com.truholdem.exception.GameException;
import com.truholdem.exception.InvalidCredentialsException;
import com.truholdem.exception.ResourceNotFoundException;
import com.truholdem.exception.TokenRefreshException;
import com.truholdem.exception.UserAlreadyExistsException;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationTrustResolver;
import org.springframework.security.authentication.AuthenticationTrustResolverImpl;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

/**
 * Turns every exception into an {@link ErrorResponse}. The security filters use it as well.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private static final String VALIDATION_MESSAGE = "Request validation failed";

    private final AuthenticationTrustResolver trustResolver = new AuthenticationTrustResolverImpl();

    @ExceptionHandler({IllegalArgumentException.class})
    public ResponseEntity<Object> handleBadRequest(RuntimeException ex, WebRequest request) {
        return respond(HttpStatus.BAD_REQUEST, ex.getMessage(), request);
    }

    @ExceptionHandler({NoSuchElementException.class, ResourceNotFoundException.class})
    public ResponseEntity<Object> handleNotFound(RuntimeException ex, WebRequest request) {
        return respond(HttpStatus.NOT_FOUND, ex.getMessage(), request);
    }

    @ExceptionHandler({IllegalStateException.class, UserAlreadyExistsException.class})
    public ResponseEntity<Object> handleConflict(RuntimeException ex, WebRequest request) {
        return respond(HttpStatus.CONFLICT, ex.getMessage(), request);
    }

    @ExceptionHandler({OptimisticLockingFailureException.class, DataIntegrityViolationException.class})
    public ResponseEntity<Object> handleConcurrentChange(RuntimeException ex, WebRequest request) {
        log.warn("Conflicting change: {}", ex.getMessage());
        return respond(HttpStatus.CONFLICT, "The data was changed by another request, please try again", request);
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    public ResponseEntity<Object> handleInvalidCredentials(InvalidCredentialsException ex, WebRequest request) {
        return respond(HttpStatus.UNAUTHORIZED, ex.getMessage(), request);
    }

    @ExceptionHandler(TokenRefreshException.class)
    public ResponseEntity<Object> handleTokenRefresh(TokenRefreshException ex, WebRequest request) {
        return respond(HttpStatus.FORBIDDEN, ex.getMessage(), request);
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<Object> handleUnauthenticated(AuthenticationException ex, WebRequest request) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        return respond(HttpStatus.UNAUTHORIZED, "Authentication required", headers, request, null);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Object> handleAccessDenied(AccessDeniedException ex, WebRequest request) {
        if (!trustResolver.isAuthenticated(SecurityContextHolder.getContext().getAuthentication())) {
            return handleUnauthenticated(null, request);
        }
        return respond(HttpStatus.FORBIDDEN, ex.getMessage(), request);
    }

    @ExceptionHandler(GameException.class)
    public ResponseEntity<Object> handleGameException(GameException ex, WebRequest request) {
        return respond(ex.getStatus(), ex.getMessage(), HttpHeaders.EMPTY, request,
                new Details(ex.getErrorCode(), null, null));
    }

    @ExceptionHandler(GameDomainException.class)
    public ResponseEntity<Object> handleGameDomainException(GameDomainException ex, WebRequest request) {
        HttpStatus status = switch (ex) {
            case InvalidActionException _ -> HttpStatus.BAD_REQUEST;
            case GameStateException _ -> HttpStatus.CONFLICT;
            case PlayerNotFoundException _ -> HttpStatus.NOT_FOUND;
        };
        return respond(status, ex.getMessage(), HttpHeaders.EMPTY, request,
                new Details(ex.getErrorCode(), ex.getContext(), null));
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<Object> handleConstraintViolation(ConstraintViolationException ex, WebRequest request) {
        List<ErrorResponse.FieldError> errors = ex.getConstraintViolations().stream()
                .map(violation -> new ErrorResponse.FieldError(
                        lastNode(violation.getPropertyPath()), violation.getMessage()))
                .toList();
        return respond(HttpStatus.BAD_REQUEST, VALIDATION_MESSAGE, HttpHeaders.EMPTY, request,
                new Details(null, null, errors));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> handleUnexpected(Exception ex, WebRequest request) {
        log.error("Unexpected error", ex);
        return respond(HttpStatus.INTERNAL_SERVER_ERROR,
                "An unexpected error occurred. Please try again later.", request);
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<ErrorResponse.FieldError> errors = ex.getBindingResult().getFieldErrors().stream()
                .map(error -> new ErrorResponse.FieldError(error.getField(), error.getDefaultMessage()))
                .toList();
        return respond(status, VALIDATION_MESSAGE, headers, request, new Details(null, null, errors));
    }

    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(
            HandlerMethodValidationException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<ErrorResponse.FieldError> errors = ex.getParameterValidationResults().stream()
                .flatMap(result -> result.getResolvableErrors().stream()
                        .map(error -> new ErrorResponse.FieldError(
                                error instanceof org.springframework.validation.FieldError field
                                        ? field.getField()
                                        : result.getMethodParameter().getParameterName(),
                                error.getDefaultMessage())))
                .toList();
        return respond(status, VALIDATION_MESSAGE, headers, request, new Details(null, null, errors));
    }

    /** Malformed JSON, wrong parameter type, unknown path, unsupported method or media type and so on. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex, Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        String detail = ex instanceof org.springframework.web.ErrorResponse spring
                ? spring.getBody().getDetail()
                : null;
        return respond(status, detail != null ? detail : "The request could not be processed", headers, request, null);
    }

    private ResponseEntity<Object> respond(HttpStatusCode status, String message, WebRequest request) {
        return respond(status, message, HttpHeaders.EMPTY, request, null);
    }

    private ResponseEntity<Object> respond(HttpStatusCode status, String message, HttpHeaders headers,
                                           WebRequest request, Details details) {
        HttpStatus known = HttpStatus.resolve(status.value());
        Details extra = details != null ? details : new Details(null, null, null);
        ErrorResponse body = new ErrorResponse(
                Instant.now(),
                status.value(),
                known != null ? known.getReasonPhrase() : "Error",
                message,
                path(request),
                MDC.get("correlationId"),
                extra.errorCode(),
                extra.context(),
                extra.fieldErrors());
        return ResponseEntity.status(status).headers(headers).body(body);
    }

    private static String path(WebRequest request) {
        return request instanceof ServletWebRequest servlet ? servlet.getRequest().getRequestURI() : null;
    }

    private static String lastNode(Path path) {
        String name = null;
        for (Path.Node node : path) {
            name = node.getName();
        }
        return name;
    }

    private record Details(String errorCode, Map<String, Object> context, List<ErrorResponse.FieldError> fieldErrors) {
    }
}
