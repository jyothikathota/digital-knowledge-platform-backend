package com.dkp.auth;

import com.dkp.auth.controller.DemoLoginController;
import com.dkp.auth.dto.AuthResponse;
import com.dkp.auth.dto.DemoLoginRequest;
import com.dkp.auth.dto.DemoLoginRole;
import com.dkp.auth.service.DemoLoginService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DemoLoginControllerTests {

    @Mock
    private DemoLoginService demoLoginService;

    @Test
    void controllerIsRestrictedToDevelopmentAndTestProfiles() {
        Profile profile = DemoLoginController.class.getAnnotation(Profile.class);

        assertArrayEquals(new String[]{"dev", "test"}, profile.value());
    }

    @Test
    void rejectsRequestWhenDemoLoginFlagIsDisabled() {
        DemoLoginController controller = new DemoLoginController(demoLoginService, false);

        ResponseEntity<AuthResponse> response =
                controller.login(request(DemoLoginRole.ADMIN));

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        verifyNoInteractions(demoLoginService);
    }

    @ParameterizedTest
    @EnumSource(DemoLoginRole.class)
    void routesEachRequestedRoleWhenEnabled(DemoLoginRole role) {
        DemoLoginController controller = new DemoLoginController(demoLoginService, true);
        AuthResponse expected = new AuthResponse("test-token", 42L, "Demo User",
                "demo@example.test", role.name(), "Demo login successful");
        when(demoLoginService.login(role)).thenReturn(expected);

        ResponseEntity<AuthResponse> response = controller.login(request(role));

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(expected, response.getBody());
        verify(demoLoginService).login(role);
    }

    private DemoLoginRequest request(DemoLoginRole role) {
        DemoLoginRequest request = new DemoLoginRequest();
        request.setRole(role);
        return request;
    }
}
