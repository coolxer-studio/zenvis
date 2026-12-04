package com.coolxer.aop;

import com.coolxer.dao.mysql.entity.User;
import com.coolxer.dao.mysql.repository.UserRepository;
import com.coolxer.service.system.DihAccessService;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DihAccessInterceptorTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private DihAccessService dihAccessService;

    private DihAccessInterceptor interceptor;

    @BeforeEach
    void setUp() {
        interceptor = new DihAccessInterceptor();
        ReflectionTestUtils.setField(interceptor, "userRepository", userRepository);
        ReflectionTestUtils.setField(interceptor, "dihAccessService", dihAccessService);
    }

    @Test
    void protectedPathsCoverRuntimeButNotAdminOrHealth() {
        assertThat(DihAccessInterceptor.requiresDihAccess("/api/v1/dih/chat")).isTrue();
        assertThat(DihAccessInterceptor.requiresDihAccess("/api/v1/dih/chat/runs/1/events")).isTrue();
        assertThat(DihAccessInterceptor.requiresDihAccess("/api/v1/dih/skills/chat-entries")).isTrue();
        assertThat(DihAccessInterceptor.requiresDihAccess("/api/v1/system/analysis-task/list")).isTrue();
        assertThat(DihAccessInterceptor.requiresDihAccess("/api/v1/dih/health")).isFalse();
        assertThat(DihAccessInterceptor.requiresDihAccess("/api/v1/dih/skills/list")).isFalse();
        assertThat(DihAccessInterceptor.requiresDihAccess("/api/v1/dih/mcp/servers/list")).isFalse();
    }

    @Test
    void allowsAuthenticatedUserWithDihAccess() throws Exception {
        User user = new User();
        user.setId(7);
        when(userRepository.findById(7)).thenReturn(user);
        when(dihAccessService.canUseDih(user)).thenReturn(true);

        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/dih/chat");
        request.setAttribute(AuthorityInterceptor.AUTHENTICATED_USER_ID_ATTR, 7);
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThat(interceptor.preHandle(request, response, new Object())).isTrue();
    }

    @Test
    void rejectsAuthenticatedUserWithoutDihAccess() throws Exception {
        User user = new User();
        user.setId(7);
        when(userRepository.findById(7)).thenReturn(user);
        when(dihAccessService.canUseDih(user)).thenReturn(false);

        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/dih/chat");
        request.setAttribute(AuthorityInterceptor.AUTHENTICATED_USER_ID_ATTR, "7");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThat(interceptor.preHandle(request, response, new Object())).isFalse();
        assertThat(response.getStatus()).isEqualTo(HttpServletResponse.SC_FORBIDDEN);
        assertThat(response.getContentAsString()).contains("\"status\":100");
    }

    @Test
    void rejectsProtectedPathWhenUserContextIsMissing() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/dih/chat-session/list");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThat(interceptor.preHandle(request, response, new Object())).isFalse();
        assertThat(response.getStatus()).isEqualTo(HttpServletResponse.SC_FORBIDDEN);
    }

    @Test
    void leavesHealthAndAdminConfigurationPathsUntouched() throws Exception {
        MockHttpServletRequest healthRequest = new MockHttpServletRequest("GET", "/api/v1/dih/health");
        MockHttpServletRequest adminRequest = new MockHttpServletRequest("GET", "/api/v1/dih/skills/list");

        assertThat(interceptor.preHandle(healthRequest, new MockHttpServletResponse(), new Object())).isTrue();
        assertThat(interceptor.preHandle(adminRequest, new MockHttpServletResponse(), new Object())).isTrue();
    }
}
