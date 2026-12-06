package com.coolxer.plugin.node.manager.service;

import jakarta.servlet.http.HttpServletRequest;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;

final class ExternalBaseUrlResolver {

    private static final Pattern HOST_PATTERN = Pattern.compile("[A-Za-z0-9._:-]+");

    private ExternalBaseUrlResolver() {
    }

    static String resolve(HttpServletRequest request, String configuredBase) {
        String configured = normalizeConfiguredBaseOrNull(configuredBase);
        if (configured != null) {
            return configured;
        }

        ForwardedParts forwarded = parseForwarded(request.getHeader("Forwarded"));
        String scheme = forwarded.scheme;
        String authority = forwarded.host;
        if (scheme == null) {
            scheme = firstValue(request.getHeader("X-Forwarded-Proto"));
        }
        if (authority == null) {
            authority = firstValue(request.getHeader("X-Forwarded-Host"));
        }
        String forwardedPort = firstValue(request.getHeader("X-Forwarded-Port"));

        String base = baseFromAuthority(defaultScheme(scheme, request), authority, forwardedPort);
        if (base != null) {
            return base;
        }

        String hostHeader = firstValue(request.getHeader("Host"));
        if (hostHeader != null && !isLoopbackAuthority(hostHeader)) {
            base = baseFromAuthority(defaultScheme(scheme, request), hostHeader, forwardedPort);
            if (base != null) {
                return base;
            }
        }

        String originBase = baseFromUri(firstValue(request.getHeader("Origin")));
        if (originBase != null && (hostHeader == null || !isLoopbackBase(originBase))) {
            return originBase;
        }
        String refererBase = baseFromUri(firstValue(request.getHeader("Referer")));
        if (refererBase != null && (hostHeader == null || !isLoopbackBase(refererBase))) {
            return refererBase;
        }

        if (hostHeader != null) {
            base = baseFromAuthority(defaultScheme(scheme, request), hostHeader, forwardedPort);
            if (base != null) {
                return base;
            }
        }

        return buildBase(defaultScheme(scheme, request), request.getServerName(), request.getServerPort());
    }

    private static boolean isLoopbackBase(String base) {
        try {
            URI uri = URI.create(base);
            return isLoopbackAuthority(uri.getAuthority());
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    static String normalizeConfiguredBase(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        URI uri;
        try {
            uri = URI.create(value.trim());
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("平台访问地址格式不正确");
        }
        String scheme = normalizeScheme(uri.getScheme());
        if (scheme == null) {
            throw new IllegalArgumentException("平台访问地址必须以 http:// 或 https:// 开头");
        }
        if (uri.getUserInfo() != null) {
            throw new IllegalArgumentException("平台访问地址不能包含用户名或密码");
        }
        String path = uri.getPath();
        if (path != null && !path.isEmpty() && !"/".equals(path)) {
            throw new IllegalArgumentException("平台访问地址不要包含 /zenvis 等路径，只填写协议、IP/域名和端口");
        }
        if (uri.getQuery() != null || uri.getFragment() != null) {
            throw new IllegalArgumentException("平台访问地址不能包含查询参数或片段");
        }
        int port = uri.getPort();
        if (port == 0 || port > 65535) {
            throw new IllegalArgumentException("平台访问地址中的端口无效");
        }
        String base = buildBase(scheme, uri.getHost(), port);
        if (base == null) {
            throw new IllegalArgumentException("平台访问地址中的 IP、域名或端口无效");
        }
        return base;
    }

    private static String normalizeConfiguredBaseOrNull(String value) {
        try {
            return normalizeConfiguredBase(value);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private static String defaultScheme(String scheme, HttpServletRequest request) {
        String normalized = normalizeScheme(scheme);
        return normalized != null ? normalized : normalizeScheme(request.getScheme());
    }

    private static String baseFromAuthority(String scheme, String authority, String fallbackPort) {
        if (authority == null || authority.isBlank()) {
            return null;
        }
        String value = authority.trim();
        int slash = value.indexOf('/');
        if (slash >= 0) {
            value = value.substring(0, slash);
        }
        int question = value.indexOf('?');
        if (question >= 0) {
            value = value.substring(0, question);
        }
        String normalizedScheme = normalizeScheme(scheme);
        if (normalizedScheme == null) {
            normalizedScheme = "http";
        }
        try {
            URI uri = URI.create(normalizedScheme + "://" + value);
            if (uri.getHost() == null || uri.getUserInfo() != null) {
                return null;
            }
            int port = uri.getPort();
            if (port < 0) {
                port = parsePort(fallbackPort);
            }
            return buildBase(normalizedScheme, uri.getHost(), port);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private static String baseFromUri(String value) {
        if (value == null || value.isBlank() || "null".equalsIgnoreCase(value.trim())) {
            return null;
        }
        try {
            URI uri = URI.create(value.trim());
            if (uri.getHost() == null || uri.getUserInfo() != null) {
                return null;
            }
            return buildBase(uri.getScheme(), uri.getHost(), uri.getPort());
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private static String buildBase(String scheme, String host, int port) {
        String normalizedScheme = normalizeScheme(scheme);
        String normalizedHost = normalizeHost(host);
        if (normalizedScheme == null || normalizedHost == null || port == 0 || port > 65535) {
            return null;
        }
        String authority = normalizedHost.contains(":")
                ? "[" + normalizedHost + "]"
                : normalizedHost;
        if (port > 0 && !isDefaultPort(normalizedScheme, port)) {
            authority = authority + ":" + port;
        }
        return normalizedScheme + "://" + authority;
    }

    private static String normalizeHost(String host) {
        if (host == null) {
            return null;
        }
        String value = host.trim();
        if (value.startsWith("[") && value.endsWith("]")) {
            value = value.substring(1, value.length() - 1);
        }
        if (value.isBlank() || !HOST_PATTERN.matcher(value).matches()) {
            return null;
        }
        return value.toLowerCase(Locale.ROOT);
    }

    private static String normalizeScheme(String scheme) {
        if (scheme == null) {
            return null;
        }
        String value = scheme.trim().toLowerCase(Locale.ROOT);
        if ("http".equals(value) || "https".equals(value)) {
            return value;
        }
        return null;
    }

    private static boolean isDefaultPort(String scheme, int port) {
        return ("http".equals(scheme) && port == 80) || ("https".equals(scheme) && port == 443);
    }

    private static int parsePort(String value) {
        if (value == null || value.isBlank()) {
            return -1;
        }
        try {
            int port = Integer.parseInt(value.trim());
            return port > 0 && port <= 65535 ? port : -1;
        } catch (NumberFormatException exception) {
            return -1;
        }
    }

    private static boolean isLoopbackAuthority(String authority) {
        String host = hostFromAuthority(authority);
        if (host == null) {
            return false;
        }
        String normalized = normalizeHost(host);
        if (normalized == null) {
            return false;
        }
        return "localhost".equals(normalized)
                || "127.0.0.1".equals(normalized)
                || normalized.startsWith("127.")
                || "0.0.0.0".equals(normalized)
                || "::1".equals(normalized)
                || "::".equals(normalized);
    }

    private static String hostFromAuthority(String authority) {
        if (authority == null || authority.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create("http://" + authority.trim());
            return uri.getHost();
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private static String firstValue(String value) {
        if (value == null) {
            return null;
        }
        int comma = value.indexOf(',');
        String first = comma >= 0 ? value.substring(0, comma) : value;
        first = first.trim();
        return first.isEmpty() ? null : first;
    }

    private static ForwardedParts parseForwarded(String header) {
        String value = firstValue(header);
        if (value == null) {
            return new ForwardedParts(null, null);
        }
        String scheme = null;
        String host = null;
        for (String part : value.split(";")) {
            int equals = part.indexOf('=');
            if (equals <= 0) {
                continue;
            }
            String key = part.substring(0, equals).trim();
            String raw = part.substring(equals + 1).trim();
            if (raw.length() >= 2 && raw.startsWith("\"") && raw.endsWith("\"")) {
                raw = raw.substring(1, raw.length() - 1).replace("\\\"", "\"");
            }
            if ("proto".equalsIgnoreCase(key)) {
                scheme = raw;
            } else if ("host".equalsIgnoreCase(key)) {
                host = raw;
            }
        }
        return new ForwardedParts(scheme, host);
    }

    private record ForwardedParts(String scheme, String host) {
    }
}
