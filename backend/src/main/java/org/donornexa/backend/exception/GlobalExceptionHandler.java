package org.donornexa.backend.exception;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.stream.Collectors;

@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<?> handleValidation(
            MethodArgumentNotValidException exception, HttpServletRequest request) {
        String message = exception.getBindingResult().getAllErrors().stream()
                .map(error -> {
                    String name = error instanceof FieldError fieldError
                            ? fieldError.getField() : error.getObjectName();
                    return name + ": " + error.getDefaultMessage();
                })
                .sorted()
                .collect(Collectors.joining("; "));
        return warnAndRespond(HttpStatus.BAD_REQUEST, message, request);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<?> handleUnreadableMessage(
            HttpMessageNotReadableException exception, HttpServletRequest request) {
        return warnAndRespond(HttpStatus.BAD_REQUEST, "Request body contains an invalid value", request);
    }

    @ExceptionHandler({
            MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class,
            ConstraintViolationException.class
    })
    public ResponseEntity<?> handleInvalidRequestParameter(Exception exception, HttpServletRequest request) {
        return warnAndRespond(HttpStatus.BAD_REQUEST, "Invalid request parameter", request);
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<?> handleNotFound(
            ResourceNotFoundException exception, HttpServletRequest request) {
        return warnAndRespond(HttpStatus.NOT_FOUND, exception.getMessage(), request);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<?> handleMissingResource(
            NoResourceFoundException exception, HttpServletRequest request) {
        return warnAndRespond(HttpStatus.NOT_FOUND, "Resource not found", request);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<?> handleMethodNotAllowed(
            HttpRequestMethodNotSupportedException exception, HttpServletRequest request) {
        return warnAndRespond(HttpStatus.METHOD_NOT_ALLOWED, "Method not allowed", request);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<?> handleUnsupportedMediaType(
            HttpMediaTypeNotSupportedException exception, HttpServletRequest request) {
        return warnAndRespond(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Content type is not supported", request);
    }

    @ExceptionHandler(BusinessRuleException.class)
    public ResponseEntity<?> handleBusinessRule(
            BusinessRuleException exception, HttpServletRequest request) {
        return warnAndRespond(HttpStatus.CONFLICT, exception.getMessage(), request);
    }

    @ExceptionHandler(InvalidUploadException.class)
    public ResponseEntity<?> handleInvalidUpload(
            InvalidUploadException exception, HttpServletRequest request) {
        return warnAndRespond(HttpStatus.BAD_REQUEST, exception.getMessage(), request);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<?> handleOversizedUpload(
            MaxUploadSizeExceededException exception, HttpServletRequest request) {
        return warnAndRespond(HttpStatus.BAD_REQUEST, "Uploaded file must not exceed 2 MB", request);
    }

    @ExceptionHandler(FileStorageException.class)
    public ResponseEntity<?> handleStorageFailure(
            FileStorageException exception, HttpServletRequest request) {
        return warnAndRespond(HttpStatus.BAD_REQUEST, exception.getMessage(), request);
    }

    @ExceptionHandler({AccessDeniedException.class, AuthenticationException.class})
    public void rethrowSecurityExceptions(RuntimeException exception) {
        throw exception;
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<?> handleUnexpected(Exception exception, HttpServletRequest request) {
        log.error("Unhandled request error on {} {}", request.getMethod(), sanitize(request.getRequestURI()), exception);
        return ErrorResponses.respond(HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred", request);
    }

    private ResponseEntity<?> warnAndRespond(HttpStatus status, String message, HttpServletRequest request) {
        // Log the failure without echoing request bodies or personal identifiers.
        log.warn("{} {} -> {}", status.value(), sanitize(request.getRequestURI()), message);
        return ErrorResponses.respond(status, message, request);
    }

    private String sanitize(String uri) {
        return uri == null ? "" : uri.replaceAll("[\\r\\n]", "_");
    }
}
