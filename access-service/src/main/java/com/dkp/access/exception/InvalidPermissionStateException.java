package com.dkp.access.exception;

public class InvalidPermissionStateException extends RuntimeException {
    public InvalidPermissionStateException() {
        super("Permission is not pending");
    }
}
