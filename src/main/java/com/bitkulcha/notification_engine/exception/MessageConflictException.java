package com.bitkulcha.notification_engine.exception;

public class MessageConflictException extends RuntimeException {

    public MessageConflictException(String message) {
        super(message);
    }
}
