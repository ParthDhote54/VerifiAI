package com.verifiai.common;

import jakarta.validation.ConstraintViolationException;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
public class ApiErrors {
    public record ErrorBody(String code, String message, String correlationId) { }

    public static ErrorBody body(String code, String message) {
        return new ErrorBody(code, message, MDC.get("correlationId"));
    }

    @ExceptionHandler(ApiException.class)
    ResponseEntity<ErrorBody> api(ApiException exception) {
        return ResponseEntity.status(exception.status()).body(body(exception.code(), exception.getMessage()));
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class,
            ConstraintViolationException.class, HandlerMethodValidationException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<ErrorBody> invalid(Exception exception) {
        return api(ApiException.invalid("Request contains missing or invalid fields"));
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    ResponseEntity<ErrorBody> concurrent(Exception exception) {
        return api(ApiException.conflict("Resource version has changed"));
    }

    @ExceptionHandler({DataAccessException.class, org.springframework.transaction.TransactionException.class})
    ResponseEntity<ErrorBody> database(Exception exception) {
        LoggerFactory.getLogger(ApiErrors.class).warn("Database operation failed type={}", exception.getClass().getSimpleName());
        return api(ApiException.databaseUnavailable());
    }
}
