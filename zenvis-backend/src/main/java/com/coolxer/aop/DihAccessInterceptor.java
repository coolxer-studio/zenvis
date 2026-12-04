package com.coolxer.aop;

import com.coolxer.commons.enums.ResultCodeEnum;
import com.coolxer.dao.mysql.entity.User;
import com.coolxer.dao.mysql.repository.UserRepository;
import com.coolxer.service.system.DihAccessService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;

import java.util.List;

/**
 * DIH 使用接口授权。
 */
@Component
@Order(3)
public class DihAccessInterceptor extends AbstractInterceptor {

    private static final AntPathMatcher PATH_MATCHER = new AntPathMatcher();

    private static final List<String> PROTECTED_PATHS = List.of(
            "/api/v1/dih/chat",
            "/api/v1/dih/chat/**",
            "/api/v1/dih/suggest",
            "/api/v1/dih/model/list",
            "/api/v1/dih/upload",
            "/api/v1/dih/upload/**",
            "/api/v1/dih/chat-session",
            "/api/v1/dih/chat-session/**",
            "/api/v1/dih/report",
            "/api/v1/dih/report/**",
            "/api/v1/dih/skills/agents",
            "/api/v1/dih/skills/options",
            "/api/v1/dih/skills/chat-entries",
            "/api/v1/dih/skills/agent/**",
            "/api/v1/dih/mcp/approvals/**",
            "/api/v1/dih/mcp/invocations/**",
            "/api/v1/system/analysis-task",
            "/api/v1/system/analysis-task/**",
            "/api/v1/system/analysis-task-schedule",
            "/api/v1/system/analysis-task-schedule/**"
    );

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private DihAccessService dihAccessService;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        if (!requiresDihAccess(request.getRequestURI())) {
            return true;
        }
        User user = resolveUser(request);
        if (dihAccessService.canUseDih(user)) {
            return true;
        }
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        writErrorInfoToResponse(response, ResultCodeEnum.NO_AUTHORITY);
        return false;
    }

    static boolean requiresDihAccess(String requestUri) {
        return PROTECTED_PATHS.stream().anyMatch(pattern -> PATH_MATCHER.match(pattern, requestUri));
    }

    private User resolveUser(HttpServletRequest request) {
        Object userId = request.getAttribute(AuthorityInterceptor.AUTHENTICATED_USER_ID_ATTR);
        if (userId instanceof Integer id) {
            return userRepository.findById(id);
        }
        if (userId instanceof String id && !id.isBlank()) {
            return userRepository.findById(Integer.valueOf(id));
        }
        return null;
    }
}
