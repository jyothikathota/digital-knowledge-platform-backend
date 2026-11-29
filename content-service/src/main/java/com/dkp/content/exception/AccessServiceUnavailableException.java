package com.dkp.content.exception;

public class AccessServiceUnavailableException extends RuntimeException {
    public AccessServiceUnavailableException() {
        super("Access service is unavailable");
    }
}
