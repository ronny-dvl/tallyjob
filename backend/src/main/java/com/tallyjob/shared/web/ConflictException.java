package com.tallyjob.shared.web;

/** Signals state conflict mapped to HTTP 409 ProblemDetail. */
public class ConflictException extends RuntimeException {
    public ConflictException(String message) {
        super(message);
    }
}
