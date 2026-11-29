package com.teampulse.web.error;

import com.teampulse.web.correlation.CorrelationIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.Nullable;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.net.URI;
import java.util.List;
import java.util.Map;

/**
 * Renders every error as RFC 9457 Problem Details with {@code traceId} and, for validation failures,
 * an {@code errors[]} array of field errors (Backend.md §8.1).
 *
 * <p>Design rules:
 * <ul>
 *   <li>Expected failures ({@link ApiException}) keep their message: it was written for clients.</li>
 *   <li>Unexpected failures are logged with the stack trace and returned as a generic 500, so no
 *       internal detail (SQL, class names, payloads) ever leaks to the caller.</li>
 *   <li>Spring MVC's own exceptions are handled by {@link ResponseEntityExceptionHandler}; we only
 *       enrich the body in {@link #handleExceptionInternal}.</li>
 * </ul>
 *
 * <p>Ordered last so more specific advices (e.g. the security starter's) win.
 */
@RestControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE)
public class ProblemDetailsExceptionHandler extends ResponseEntityExceptionHandler {

    /** Base URI of problem types; a type is {@code <base>/<slug>}. */
    public static final String PROBLEM_TYPE_BASE = "https://teampulse.example.com/problems/";

    private static final Logger log = LoggerFactory.getLogger(ProblemDetailsExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    ResponseEntity<Object> handleApiException(ApiException ex, HttpServletRequest request) {
        ProblemDetail body = problem(ex.status(), ex.typeSlug(), ex.getMessage(), request);
        HttpHeaders headers = new HttpHeaders();

        if (ex instanceof ApiExceptions.InvalidRequestException invalid && invalid.field() != null) {
            body.setProperty("errors", List.of(fieldError(invalid.field(), invalid.getMessage())));
        }
        if (ex instanceof ApiExceptions.DependencyUnavailableException unavailable) {
            headers.set(HttpHeaders.RETRY_AFTER, Integer.toString(unavailable.retryAfterSeconds()));
            log.warn("Dependency unavailable: {}", ex.getMessage(), ex.getCause());
        }
        return ResponseEntity.status(ex.status()).headers(headers).body(body);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    ResponseEntity<Object> handleConstraintViolation(ConstraintViolationException ex, HttpServletRequest request) {
        ProblemDetail body = problem(HttpStatus.BAD_REQUEST, "validation-failed", "Request validation failed", request);
        body.setProperty("errors", ex.getConstraintViolations().stream()
                .map(v -> fieldError(v.getPropertyPath().toString(), v.getMessage()))
                .toList());
        return ResponseEntity.badRequest().body(body);
    }

    /** Concurrent modification detected by {@code @Version} (ADR-012). */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    ResponseEntity<Object> handleOptimisticLock(OptimisticLockingFailureException ex, HttpServletRequest request) {
        log.info("Optimistic lock conflict on {}", request.getRequestURI());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem(HttpStatus.CONFLICT, "concurrent-modification",
                "The resource was modified concurrently; reload and retry", request));
    }

    /** Unique/foreign-key violations: report a conflict without echoing database details. */
    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<Object> handleDataIntegrity(DataIntegrityViolationException ex, HttpServletRequest request) {
        log.info("Data integrity violation on {}: {}", request.getRequestURI(), ex.getMostSpecificCause().getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem(HttpStatus.CONFLICT, "conflict",
                "The request conflicts with existing data", request));
    }

    /** Last line of defence: log everything, reveal nothing. */
    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> handleUnexpected(Exception ex, HttpServletRequest request) {
        log.error("Unhandled exception on {} {}", request.getMethod(), request.getRequestURI(), ex);
        return ResponseEntity.internalServerError().body(problem(HttpStatus.INTERNAL_SERVER_ERROR, "internal-error",
                "An unexpected error occurred", request));
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
                                                                  HttpHeaders headers, HttpStatusCode status,
                                                                  WebRequest request) {
        ProblemDetail body = ex.getBody();
        body.setType(URI.create(PROBLEM_TYPE_BASE + "validation-failed"));
        body.setProperty("errors", ex.getBindingResult().getFieldErrors().stream()
                .map(ProblemDetailsExceptionHandler::fieldError)
                .toList());
        return handleExceptionInternal(ex, body, headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException ex,
                                                                            HttpHeaders headers,
                                                                            HttpStatusCode status,
                                                                            WebRequest request) {
        ProblemDetail body = ex.getBody();
        body.setType(URI.create(PROBLEM_TYPE_BASE + "validation-failed"));
        body.setProperty("errors", ex.getParameterValidationResults().stream()
                .flatMap(result -> result.getResolvableErrors().stream()
                        .map(error -> fieldError(result.getMethodParameter().getParameterName(),
                                error.getDefaultMessage())))
                .toList());
        return handleExceptionInternal(ex, body, headers, status, request);
    }

    /** Adds {@code traceId} and {@code instance} to every body produced by Spring MVC's handlers. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, @Nullable Object body, HttpHeaders headers,
                                                             HttpStatusCode statusCode, WebRequest request) {
        if (body instanceof ProblemDetail problemDetail) {
            problemDetail.setProperty("traceId", currentTraceId());
            if (request instanceof ServletWebRequest servletRequest && problemDetail.getInstance() == null) {
                problemDetail.setInstance(URI.create(servletRequest.getRequest().getRequestURI()));
            }
        }
        return super.handleExceptionInternal(ex, body, headers, statusCode, request);
    }

    private static ProblemDetail problem(HttpStatusCode status, String typeSlug, String detail,
                                         HttpServletRequest request) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(status, detail);
        body.setType(URI.create(PROBLEM_TYPE_BASE + typeSlug));
        body.setInstance(URI.create(request.getRequestURI()));
        body.setProperty("traceId", currentTraceId());
        return body;
    }

    private static Map<String, String> fieldError(FieldError error) {
        return fieldError(error.getField(), error.getDefaultMessage());
    }

    private static Map<String, String> fieldError(String field, @Nullable String message) {
        return Map.of("field", field == null ? "" : field, "message", message == null ? "invalid" : message);
    }

    /** Prefers the OpenTelemetry trace id; falls back to the correlation id set by {@link CorrelationIdFilter}. */
    private static String currentTraceId() {
        String traceId = MDC.get("traceId");
        return traceId != null ? traceId : MDC.get(CorrelationIdFilter.MDC_KEY);
    }
}
