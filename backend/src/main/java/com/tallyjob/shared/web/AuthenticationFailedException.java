package com.tallyjob.shared.web;

/** Signals authentication failure mapped to HTTP 401 ProblemDetail. */
public class AuthenticationFailedException extends RuntimeException {
    public AuthenticationFailedException(String message) {
        super(message);
    }
}
