package com.dkp.auth.dto;

import jakarta.validation.constraints.NotBlank;

public class UserRoleUpdateRequest {

    @NotBlank(message = "Role is required")
    private String role;

    public UserRoleUpdateRequest() {
    }

    public UserRoleUpdateRequest(String role) {
        this.role = role;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }
}
