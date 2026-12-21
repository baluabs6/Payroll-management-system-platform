package com.payroll.payroll.api;

import com.payroll.payroll.service.PayslipNotFoundException;
import com.payroll.payroll.support.Exceptions;
import feign.FeignException;
import java.time.format.DateTimeParseException;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {

    private static ResponseEntity<Map<String, String>> body(HttpStatus s, String msg) {
        return ResponseEntity.status(s).body(Map.of("error", msg == null ? s.getReasonPhrase() : msg));
    }

    @ExceptionHandler({PayslipNotFoundException.class, Exceptions.NotFound.class, Exceptions.FeatureDisabled.class})
    ResponseEntity<Map<String, String>> notFound(RuntimeException e) {
        return body(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler(Exceptions.Conflict.class)
    ResponseEntity<Map<String, String>> conflict(Exceptions.Conflict e) {
        return body(HttpStatus.CONFLICT, e.getMessage());
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<Map<String, String>> integrity(DataIntegrityViolationException e) {
        return body(HttpStatus.CONFLICT, "conflicting record already exists");
    }

    @ExceptionHandler({DateTimeParseException.class, IllegalArgumentException.class})
    ResponseEntity<Map<String, String>> badRequest(Exception e) {
        String msg = e instanceof DateTimeParseException ? "period must use the format yyyy-MM" : e.getMessage();
        return body(HttpStatus.BAD_REQUEST, msg);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<Map<String, String>> invalid(MethodArgumentNotValidException e) {
        var f = e.getBindingResult().getFieldError();
        return body(HttpStatus.BAD_REQUEST, f == null ? "validation failed" : f.getField() + " " + f.getDefaultMessage());
    }

    @ExceptionHandler(FeignException.class)
    ResponseEntity<Map<String, String>> upstream(FeignException e) {
        HttpStatus status = (e.status() == 401 || e.status() == 403) ? HttpStatus.FORBIDDEN
                : e.status() == 404 ? HttpStatus.NOT_FOUND : HttpStatus.BAD_GATEWAY;
        return body(status, "employee-service call failed (" + e.status() + ")");
    }
}
