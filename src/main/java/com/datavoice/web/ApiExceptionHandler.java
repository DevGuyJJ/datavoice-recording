package com.datavoice.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ProblemDetail handle(ApiException e) {
        if (e.getCause() != null) {
            log.warn("{}: {}", e.getMessage(), e.getCause().toString());
        }
        return ProblemDetail.forStatusAndDetail(e.status(), e.getMessage());
    }
}
