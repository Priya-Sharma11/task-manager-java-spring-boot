package com.example.taskservice.exception;

import org.springframework.http.HttpStatus;

public class TaskApiException extends RuntimeException {

    private final HttpStatus httpStatus;

    public TaskApiException(String message) {
        this(message, HttpStatus.BAD_REQUEST);
    }

    public TaskApiException(String message, HttpStatus httpStatus) {
        super(message);
        this.httpStatus = httpStatus;
    }

    public HttpStatus getHttpStatus() {
        return httpStatus;
    }
}
