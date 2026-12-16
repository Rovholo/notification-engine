package com.bitkulcha.notification_engine.exception;

public class SuperUserRequiredException extends RuntimeException {

    public SuperUserRequiredException(String message) {
        super(message);
    }
}
