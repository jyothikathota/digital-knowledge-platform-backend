package com.dkp.auth.controller;

import com.dkp.auth.dto.AuthResponse;
import com.dkp.auth.dto.DemoLoginRequest;
import com.dkp.auth.service.DemoLoginService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile({"dev", "test"})
@RequestMapping("/api/auth")
public class DemoLoginController {

    private final DemoLoginService demoLoginService;
    private final boolean enabled;

    public DemoLoginController(
            DemoLoginService demoLoginService,
            @Value("${app.demo-login.enabled:${DEMO_LOGIN_ENABLED:false}}") boolean enabled) {
        this.demoLoginService = demoLoginService;
        this.enabled = enabled;
    }

    @PostMapping("/demo-login")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody DemoLoginRequest request) {
        if (!enabled) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }
        return ResponseEntity.ok(demoLoginService.login(request.getRole()));
    }
}
