package com.college.controllers;

import com.college.config.AuthInterceptor;
import com.college.models.AppUser;
import com.college.responses.BasicResponse;
import com.college.responses.ErrorResponse;
import com.college.responses.UserResponse;
import com.college.services.AuthService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.Optional;

@RestController
public class AuthController {

    public record RegisterRequest(String username, String displayName, String password) {
    }

    public record LoginRequest(String username, String password) {
    }

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    public ResponseEntity<BasicResponse> register(@RequestBody RegisterRequest request) {
        try {
            Optional<AppUser> user = authService.register(
                    request.username(), request.displayName(), request.password());
            return user.map(this::loggedIn).orElseGet(() -> error(
                    HttpStatus.CONFLICT, ErrorResponse.USERNAME_TAKEN, "שם המשתמש כבר תפוס. אפשר לבחור שם אחר."));
        } catch (IllegalArgumentException e) {
            return error(HttpStatus.BAD_REQUEST, ErrorResponse.INVALID_INPUT, e.getMessage());
        }
    }

    @PostMapping("/login")
    public ResponseEntity<BasicResponse> login(@RequestBody LoginRequest request) {
        return authService.authenticate(request.username(), request.password())
                .map(this::loggedIn)
                .orElseGet(() -> error(HttpStatus.UNAUTHORIZED, ErrorResponse.WRONG_CREDENTIALS,
                        "שם המשתמש או הסיסמה שגויים."));
    }

    @PostMapping("/logout")
    public ResponseEntity<BasicResponse> logout(
            @CookieValue(name = AuthInterceptor.SESSION_COOKIE, required = false) String token) {
        authService.closeSession(token);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, sessionCookie("", Duration.ZERO))
                .body(new BasicResponse(true, null));
    }

    @GetMapping("/me")
    public UserResponse me(@RequestAttribute(AuthInterceptor.CURRENT_USER) AppUser user) {
        return new UserResponse(user);
    }

    private ResponseEntity<BasicResponse> loggedIn(AppUser user) {
        String token = authService.openSession(user.id());
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, sessionCookie(token, AuthService.SESSION_LENGTH))
                .body(new UserResponse(user));
    }

    private static ResponseEntity<BasicResponse> error(HttpStatus status, int code, String message) {
        return ResponseEntity.status(status).body(new ErrorResponse(code, message));
    }

    /** HttpOnly מונע מקוד JavaScript לקרוא את העוגייה, ו-SameSite מונע שליחה שלה מאתרים אחרים. */
    private static String sessionCookie(String value, Duration maxAge) {
        return ResponseCookie.from(AuthInterceptor.SESSION_COOKIE, value)
                .httpOnly(true).sameSite("Strict").path("/").maxAge(maxAge).build().toString();
    }
}
