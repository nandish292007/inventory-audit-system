package com.inventory.exception;

/** Wraps low-level SQL failures so the rest of the app never handles SQLException directly. */
public class DataAccessException extends RuntimeException {
    public DataAccessException(String message, Throwable cause) {
        super(message, cause);
    }
}
