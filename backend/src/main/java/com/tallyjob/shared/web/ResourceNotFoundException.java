package com.tallyjob.shared.web;

/** Signals missing resource mapped to HTTP 404 ProblemDetail. */
public class ResourceNotFoundException extends RuntimeException {
    public ResourceNotFoundException(String message) {
        super(message);
    }
}
