package com.college.config;

import com.college.models.AppUser;
import com.college.responses.ErrorResponse;
import com.college.services.AuthService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.util.WebUtils;

import java.io.IOException;
import java.util.Optional;

/**
 * רץ לפני כל בקשה מוגנת. מזהה את המשתמש לפי העוגייה ומעביר את המזהה שלו לבקר.
 * הבקרים לא מקבלים מהלקוח את זהות המשתמש הפועל, ולכן אי אפשר לפעול בשם אחר.
 */
@Component
public class AuthInterceptor implements HandlerInterceptor {

    public static final String SESSION_COOKIE = "tyt_session";
    public static final String CURRENT_USER = "currentUser";

    private final AuthService authService;
    private final ObjectMapper objectMapper;

    public AuthInterceptor(AuthService authService, ObjectMapper objectMapper) {
        this.authService = authService;
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        if (HttpMethod.OPTIONS.matches(request.getMethod())) {
            return true; // בדיקת CORS מקדימה של הדפדפן, נשלחת בלי עוגיות
        }
        if (request.getDispatcherType() == DispatcherType.ASYNC) {
            return true; // סיום של חיבור חי שכבר נבדק כשנפתח
        }
        Cookie cookie = WebUtils.getCookie(request, SESSION_COOKIE);
        Optional<AppUser> user = authService.findLoggedInUser(cookie == null ? null : cookie.getValue());
        if (user.isPresent()) {
            request.setAttribute(CURRENT_USER, user.get());
            return true;
        }
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json;charset=UTF-8");
        objectMapper.writeValue(response.getWriter(),
                new ErrorResponse(ErrorResponse.NOT_LOGGED_IN, "צריך להתחבר כדי להמשיך."));
        return false;
    }
}
