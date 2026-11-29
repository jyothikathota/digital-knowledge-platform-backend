package com.dkp.auth;

import com.dkp.auth.dto.LoginRequest;
import com.dkp.auth.dto.RegisterRequest;
import com.dkp.auth.dto.ForgotPasswordRequest;
import com.dkp.auth.dto.ResetPasswordRequest;
import com.dkp.auth.exception.GlobalExceptionHandler;
import com.dkp.auth.entity.PasswordResetToken;
import com.dkp.auth.repository.PasswordResetTokenRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.dkp.auth.entity.User;
import com.dkp.auth.repository.UserRepository;
import java.util.UUID;
import java.util.Date;
import java.time.LocalDateTime;
import org.springframework.beans.factory.annotation.Value;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@ExtendWith(OutputCaptureExtension.class)
class AuthControllerTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private PasswordResetTokenRepository passwordResetTokenRepository;

    @Autowired
    private GlobalExceptionHandler globalExceptionHandler;

    @Value("${jwt.secret}")
    private String jwtSecret;

    private String registerStudent() throws Exception {
        String suffix = UUID.randomUUID().toString();
        String email = "student-" + suffix + "@example.com";
        RegisterRequest request = new RegisterRequest(
                "Test Student",
                email,
                "Password@123",
                "STUDENT"
        );

        String response = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        return objectMapper.readTree(response).get("token").asText();
    }

    private String[] registerStudentSession() throws Exception {
        String suffix = UUID.randomUUID().toString();
        String email = "student-" + suffix + "@example.com";
        RegisterRequest request = new RegisterRequest(
                "Test Student",
                email,
                "Password@123",
                "STUDENT"
        );

        String response = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        var json = objectMapper.readTree(response);
        return new String[]{
                json.get("token").asText(),
                json.get("userId").asText()
        };
    }

    private String loginUser(String email, String password) throws Exception {
        LoginRequest request = new LoginRequest(email, password);
        String response = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(response).get("token").asText();
    }

    private User createAdmin() {
        String email = "admin-" + UUID.randomUUID() + "@example.com";
        User admin = new User();
        admin.setName("Test Admin");
        admin.setEmail(email);
        admin.setPassword(passwordEncoder.encode("Password@123"));
        admin.setRole("ADMIN");
        return userRepository.save(admin);
    }

    @Test
    void testRegisterAndLoginIntegration() throws Exception {
        RegisterRequest registerRequest = new RegisterRequest(
                "Jyothika",
                "jyothika.test@example.com",
                "Password@123",
                "STUDENT"
        );

        // 1. Test POST /api/auth/register
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(registerRequest)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.token").exists())
                .andExpect(jsonPath("$.email").value("jyothika.test@example.com"))
                .andExpect(jsonPath("$.role").value("STUDENT"));

        // 2. Test POST /api/auth/login
        LoginRequest loginRequest = new LoginRequest(
                "jyothika.test@example.com",
                "Password@123"
        );

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginRequest)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").exists())
                .andExpect(jsonPath("$.email").value("jyothika.test@example.com"));

        // 3. Test Invalid Credentials Login
        LoginRequest badLogin = new LoginRequest(
                "jyothika.test@example.com",
                "WrongPassword"
        );

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(badLogin)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void testRegisterValidationFailure() throws Exception {
        // Missing name and password too short
        RegisterRequest invalidRequest = new RegisterRequest(
                "",
                "invalid-email",
                "123",
                "STUDENT"
        );

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidRequest)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void testValidateTokenAcceptsBearerTokenWithoutEchoingIt() throws Exception {
        String token = registerStudent();

        mockMvc.perform(get("/api/auth/validate")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.token").doesNotExist())
                .andExpect(jsonPath("$").isMap());
    }

    @Test
    void testPasswordResetRejectsPreviouslyIssuedToken() throws Exception {
        String[] session = registerStudentSession();
        User user = userRepository.findById(Long.parseLong(session[1])).orElseThrow();
        PasswordResetToken resetToken = new PasswordResetToken();
        resetToken.setToken(UUID.randomUUID().toString());
        resetToken.setEmail(user.getEmail());
        resetToken.setExpiryDate(LocalDateTime.now().plusHours(1));
        resetToken.setUsed(false);
        passwordResetTokenRepository.save(resetToken);

        mockMvc.perform(post("/api/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new ResetPasswordRequest(resetToken.getToken(), "NewPassword@123"))))
                .andExpect(status().isOk());

        org.junit.jupiter.api.Assertions.assertEquals(
                1L, userRepository.findById(user.getId()).orElseThrow().getTokenVersion());
        mockMvc.perform(get("/api/auth/profile/" + session[1])
                        .header("Authorization", "Bearer " + session[0]))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void testRoleChangeRejectsPreviouslyIssuedToken() throws Exception {
        User admin = createAdmin();
        String adminToken = loginUser(admin.getEmail(), "Password@123");
        String[] target = registerStudentSession();

        mockMvc.perform(put("/api/auth/users/" + target[1] + "/role")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"INSTRUCTOR\"}"))
                .andExpect(status().isOk());

        org.junit.jupiter.api.Assertions.assertEquals(
                1L, userRepository.findById(Long.parseLong(target[1])).orElseThrow().getTokenVersion());
        mockMvc.perform(get("/api/auth/profile/" + target[1])
                        .header("Authorization", "Bearer " + target[0]))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void testDeletedUsersTokenIsRejected() throws Exception {
        String[] session = registerStudentSession();
        userRepository.deleteById(Long.parseLong(session[1]));

        mockMvc.perform(get("/api/auth/profile/" + session[1])
                        .header("Authorization", "Bearer " + session[0]))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void testTokenWithoutVersionClaimIsRejected() throws Exception {
        String[] session = registerStudentSession();
        User user = userRepository.findById(Long.parseLong(session[1])).orElseThrow();
        Date now = new Date();
        String tokenWithoutVersion = Jwts.builder()
                .subject(user.getEmail())
                .claim("userId", user.getId())
                .claim("role", user.getRole())
                .issuedAt(now)
                .expiration(new Date(now.getTime() + 60_000))
                .signWith(Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8)))
                .compact();

        mockMvc.perform(get("/api/auth/profile/" + session[1])
                        .header("Authorization", "Bearer " + tokenWithoutVersion))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void testTokenWithMismatchedAccountIdentityIsRejected() throws Exception {
        String[] first = registerStudentSession();
        String[] second = registerStudentSession();
        User firstUser = userRepository.findById(Long.parseLong(first[1])).orElseThrow();
        User secondUser = userRepository.findById(Long.parseLong(second[1])).orElseThrow();
        Date now = new Date();
        String mismatchedToken = Jwts.builder()
                        .subject(firstUser.getEmail())
                        .claim("userId", secondUser.getId())
                        .claim("role", firstUser.getRole())
                        .claim("tokenVersion", firstUser.getTokenVersion())
                        .issuedAt(now)
                        .expiration(new Date(now.getTime() + 60_000))
                        .signWith(Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8)))
                        .compact();

        mockMvc.perform(get("/api/auth/profile/" + secondUser.getId())
                                .header("Authorization", "Bearer " + mismatchedToken))
                        .andExpect(status().isUnauthorized());
    }

    @Test
    void testValidateTokenRejectsMissingMalformedAndExpiredTokens() throws Exception {
        mockMvc.perform(get("/api/auth/validate"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(false))
                .andExpect(jsonPath("$.token").doesNotExist());

        String validToken = registerStudent();
        mockMvc.perform(get("/api/auth/validate")
                        .queryParam("token", validToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(false))
                .andExpect(jsonPath("$.token").doesNotExist());

        mockMvc.perform(get("/api/auth/validate")
                        .header("Authorization", "Bearer not-a-jwt"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(false))
                .andExpect(jsonPath("$.token").doesNotExist());

        Date expiredAt = new Date(System.currentTimeMillis() - 60_000);
        String expiredToken = Jwts.builder()
                .subject("expired-test@example.com")
                .issuedAt(new Date(expiredAt.getTime() - 60_000))
                .expiration(expiredAt)
                .signWith(Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8)))
                .compact();

        mockMvc.perform(get("/api/auth/validate")
                        .header("Authorization", "Bearer " + expiredToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(false))
                .andExpect(jsonPath("$.token").doesNotExist());
    }

    @Test
    void testProtectedEndpointsRejectUnauthenticatedRequests() throws Exception {
        mockMvc.perform(get("/api/auth/profile/1"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/auth/users"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/auth/stats"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(delete("/api/auth/users/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void testStudentCannotAccessAdminOperations() throws Exception {
        String studentToken = registerStudent();

        mockMvc.perform(get("/api/auth/users")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/auth/stats")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/auth/users/1/role")
                        .header("Authorization", "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"ADMIN\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/auth/users/1")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void testAdminCanAccessAdminOperations() throws Exception {
        User admin = createAdmin();
        String adminToken = loginUser(admin.getEmail(), "Password@123");
        String[] target = registerStudentSession();

        mockMvc.perform(get("/api/auth/users")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());

        mockMvc.perform(get("/api/auth/stats")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalUsers").exists());

        mockMvc.perform(put("/api/auth/users/" + target[1] + "/role")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"INSTRUCTOR\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("INSTRUCTOR"));

        mockMvc.perform(delete("/api/auth/users/" + target[1])
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());
    }

    @Test
    void testUserCanOnlyAccessOwnProfile() throws Exception {
        String[] first = registerStudentSession();
        String[] second = registerStudentSession();
        String firstToken = first[0];
        String firstId = first[1];
        String secondId = second[1];

        mockMvc.perform(get("/api/auth/profile/" + firstId)
                        .header("Authorization", "Bearer " + firstToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(Long.parseLong(firstId)));

        mockMvc.perform(get("/api/auth/profile/" + secondId)
                        .header("Authorization", "Bearer " + firstToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/auth/profile/" + secondId)
                        .header("Authorization", "Bearer " + firstToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Unauthorized Rename\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void testForgotPasswordDoesNotLogResetToken(CapturedOutput output) throws Exception {
        User user = new User();
        user.setName("Reset Test User");
        user.setEmail("reset-" + UUID.randomUUID() + "@example.com");
        user.setPassword(passwordEncoder.encode("Password@123"));
        user.setRole("STUDENT");
        user = userRepository.save(user);
        final String resetEmail = user.getEmail();

        mockMvc.perform(post("/api/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new ForgotPasswordRequest(resetEmail))))
                .andExpect(status().isOk());

        String resetToken = passwordResetTokenRepository.findAll().stream()
                .filter(token -> resetEmail.equals(token.getEmail()))
                .findFirst()
                .orElseThrow()
                .getToken();

        org.junit.jupiter.api.Assertions.assertFalse(output.getOut().contains(resetToken));
        org.junit.jupiter.api.Assertions.assertFalse(output.getAll().contains(resetToken));
    }

    @Test
    void testDemotedAdminExistingJwtIsRejected() throws Exception {
        User admin = createAdmin();
        String adminToken = loginUser(admin.getEmail(), "Password@123");
        String[] target = registerStudentSession();

        admin.setRole("STUDENT");
        userRepository.save(admin);

        mockMvc.perform(get("/api/auth/profile/" + target[1])
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void testCurrentAdminCanAccessAnotherProfile() throws Exception {
        User admin = createAdmin();
        String adminToken = loginUser(admin.getEmail(), "Password@123");
        String[] target = registerStudentSession();

        mockMvc.perform(get("/api/auth/profile/" + target[1])
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(Long.parseLong(target[1])));
    }

    @Test
    void testGenericExceptionResponseDoesNotLeakDetails() {
        ResponseEntity<java.util.Map<String, Object>> response =
                globalExceptionHandler.handleGenericException(
                        new RuntimeException("private database connection details"));

        org.junit.jupiter.api.Assertions.assertEquals(500, response.getStatusCode().value());
        org.junit.jupiter.api.Assertions.assertEquals(
                "Internal server error",
                response.getBody().get("message"));
        org.junit.jupiter.api.Assertions.assertFalse(
                response.getBody().toString().contains("private database connection details"));
    }
}
