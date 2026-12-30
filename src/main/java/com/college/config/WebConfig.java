package com.college.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final AuthInterceptor authInterceptor;
    private final String clientOrigin;

    public WebConfig(AuthInterceptor authInterceptor, @Value("${app.client-origin}") String clientOrigin) {
        this.authInterceptor = authInterceptor;
        this.clientOrigin = clientOrigin;
    }

    /** כל נתיב מוגן כברירת מחדל. רק הנתיבים שברשימה פתוחים בלי התחברות. */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authInterceptor).excludePathPatterns(
                "/get-system-info", "/get-team-members", "/register", "/login", "/logout", "/error");
    }

    /** רק האתר שלנו רשאי לשלוח בקשות עם עוגיית ההתחברות. */
    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/**")
                .allowedOrigins(clientOrigin)
                .allowedMethods("GET", "POST", "PUT", "DELETE")
                .allowCredentials(true);
    }
}
