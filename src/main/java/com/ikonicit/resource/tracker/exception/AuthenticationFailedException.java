package com.ikonicit.resource.tracker.exception;

/**
 * Thrown when a login attempt fails (wrong email or wrong password).
 * Returned to the client as HTTP 401.
 */
public class AuthenticationFailedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public AuthenticationFailedException(String message) {
        super(message);
    }
}