package com.workshop.loanservice.migration;

/** A legacy string value that cannot be converted to its modern type. */
public class MalformedValueException extends RuntimeException {

    public MalformedValueException(String message) {
        super(message);
    }
}
