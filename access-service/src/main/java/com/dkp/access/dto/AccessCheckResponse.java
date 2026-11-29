package com.dkp.access.dto;

public class AccessCheckResponse {

    private boolean hasAccess;
    private String status;
    private AccessResponse permission;
    private String message;

    public AccessCheckResponse() {
    }

    public AccessCheckResponse(boolean hasAccess, String status, AccessResponse permission, String message) {
        this.hasAccess = hasAccess;
        this.status = status;
        this.permission = permission;
        this.message = message;
    }

    public boolean isHasAccess() {
        return hasAccess;
    }

    public void setHasAccess(boolean hasAccess) {
        this.hasAccess = hasAccess;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public AccessResponse getPermission() {
        return permission;
    }

    public void setPermission(AccessResponse permission) {
        this.permission = permission;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }
}
