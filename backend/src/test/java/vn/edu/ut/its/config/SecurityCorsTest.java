package vn.edu.ut.its.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.cors.CorsConfiguration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SecurityCorsTest {
    private final SecurityConfig securityConfig = new SecurityConfig(null, new ObjectMapper());

    @Test
    void acceptsConfiguredOriginsOnly() {
        var source = securityConfig.corsConfigurationSource(
                "https://its.example.com, https://admin.example.com");
        CorsConfiguration cors = source.getCorsConfiguration(
                new MockHttpServletRequest("OPTIONS", "/api/v1/auth/login"));

        assertEquals("https://its.example.com", cors.checkOrigin("https://its.example.com"));
        assertEquals("https://admin.example.com", cors.checkOrigin("https://admin.example.com"));
        assertNull(cors.checkOrigin("https://other.example.com"));
    }

    @Test
    void rejectsWildcardWhenCredentialsAreAllowed() {
        assertThrows(IllegalArgumentException.class,
                () -> securityConfig.corsConfigurationSource("*"));
    }
}
