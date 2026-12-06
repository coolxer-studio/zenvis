package com.coolxer.plugin.denoise.service;

import com.coolxer.plugin.denoise.api.ApiException;
import com.coolxer.plugin.denoise.model.ApiModels.AuthStatus;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuthServiceTest {

    private final AuthService authService = new AuthService();

    @Test
    void anonymousUserIsReadOnlyAndCannotWrite() {
        MockHttpServletRequest request = new MockHttpServletRequest();

        AuthStatus status = authService.status(request);
        assertFalse(status.canWrite());
        assertEquals("PAGE", status.authMode());

        AuthService.Operator operator = authService.current(request);
        assertEquals("anonymous", operator.id());
        assertEquals("anonymous", operator.name());
        assertEquals("PAGE", operator.source());
        assertFalse(operator.writable());

        ApiException exception = assertThrows(ApiException.class,
                () -> authService.requireWrite(request));
        assertEquals(HttpStatus.FORBIDDEN, exception.getStatus());
        assertEquals("当前用户未登录或无有效会话，无法执行写操作", exception.getMessage());
    }

    @Test
    void authenticatedPageUserCanWriteAndKeepsAuditIdentity() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(AuthService.AUTHENTICATED_USER_ID_ATTR, "42");
        request.setAttribute(AuthService.AUTHENTICATED_USER_NAME_ATTR, "alice");

        AuthService.Operator operator = authService.requireWrite(request);
        assertEquals("42", operator.id());
        assertEquals("alice", operator.name());
        assertEquals("PAGE", operator.source());
        assertTrue(operator.writable());

        AuthStatus status = authService.status(request);
        assertTrue(status.canWrite());
        assertEquals("PAGE", status.authMode());
    }

    @Test
    void apiBearerUserCanWrite() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(AuthService.API_BEARER_USER_ID_ATTR, 7L);
        request.setAttribute(AuthService.API_BEARER_USER_NAME_ATTR, "automation");

        AuthService.Operator operator = authService.requireWrite(request);
        assertEquals("7", operator.id());
        assertEquals("automation", operator.name());
        assertEquals("API", operator.source());
        assertTrue(operator.writable());

        AuthStatus status = authService.status(request);
        assertTrue(status.canWrite());
        assertEquals("API", status.authMode());
    }
}
