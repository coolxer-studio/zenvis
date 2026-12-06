package com.coolxer.plugin.denoise.service;

import com.coolxer.plugin.denoise.api.ApiException;
import com.coolxer.plugin.denoise.model.ApiModels.AuthStatus;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

    public static final String API_BEARER_USER_ID_ATTR = "zenvis.apiBearer.userId";
    public static final String API_BEARER_USER_NAME_ATTR = "zenvis.apiBearer.userName";
    public static final String AUTHENTICATED_USER_ID_ATTR = "zenvis.authenticated.userId";
    public static final String AUTHENTICATED_USER_NAME_ATTR = "zenvis.authenticated.userName";

    public AuthStatus status(HttpServletRequest request) {
        Operator operator = current(request);
        return new AuthStatus(operator.writable(), operator.source());
    }

    public Operator requireWrite(HttpServletRequest request) {
        Operator operator = current(request);
        if (!operator.writable()) {
            throw ApiException.forbidden("当前用户未登录或无有效会话，无法执行写操作");
        }
        return operator;
    }

    public Operator current(HttpServletRequest request) {
        if (request == null) {
            return new Operator("anonymous", "anonymous", "PAGE", false);
        }
        Object bearerId = request.getAttribute(API_BEARER_USER_ID_ATTR);
        if (bearerId != null) {
            Object name = request.getAttribute(API_BEARER_USER_NAME_ATTR);
            return new Operator(String.valueOf(bearerId),
                    name == null ? String.valueOf(bearerId) : String.valueOf(name), "API", true);
        }
        Object userId = request.getAttribute(AUTHENTICATED_USER_ID_ATTR);
        if (userId == null) {
            return new Operator("anonymous", "anonymous", "PAGE", false);
        }
        Object name = request.getAttribute(AUTHENTICATED_USER_NAME_ATTR);
        String id = String.valueOf(userId);
        return new Operator(id, name == null ? id : String.valueOf(name), "PAGE", true);
    }

    public record Operator(String id, String name, String source, boolean writable) {
        public static Operator system() {
            return new Operator("system", "system", "WORKER", true);
        }
    }
}
