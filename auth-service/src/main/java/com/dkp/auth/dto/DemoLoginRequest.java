package com.dkp.auth.dto;

import jakarta.validation.constraints.NotNull;

public class DemoLoginRequest {

    @NotNull
    private DemoLoginRole role;

    public DemoLoginRole getRole() {
        return role;
    }

    public void setRole(DemoLoginRole role) {
        this.role = role;
    }
}
