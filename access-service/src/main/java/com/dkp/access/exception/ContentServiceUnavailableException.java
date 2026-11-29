package com.dkp.access.exception;

public class ContentServiceUnavailableException extends RuntimeException {
    public ContentServiceUnavailableException() {
        super("Content service is unavailable");
    }
}
