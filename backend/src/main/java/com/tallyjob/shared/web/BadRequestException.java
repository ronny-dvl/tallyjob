package com.tallyjob.shared.web;

/** Signals invalid client input mapped to HTTP 400 ProblemDetail. */
public class BadRequestException extends RuntimeException {
    public BadRequestException(String message) {
        super(message);
    }
}
