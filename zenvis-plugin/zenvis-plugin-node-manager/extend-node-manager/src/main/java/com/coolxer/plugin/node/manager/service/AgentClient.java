package com.coolxer.plugin.node.manager.service;

import com.coolxer.plugin.node.manager.model.ApiModels.NodeView;
import com.coolxer.plugin.node.manager.util.JsonSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Component
public class AgentClient {

    private static final Logger LOG = LoggerFactory.getLogger(AgentClient.class);

    private final NodeCredentialService credentials;
    private final HttpClient secureClient;
    private final HttpClient insecureClient;

    public AgentClient(NodeCredentialService credentials) {
        this.credentials = credentials;
        this.secureClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        this.insecureClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER)
                .sslContext(insecureSslContext())
                .build();
    }

    public Map<String, Object> health(NodeView node) {
        return get(node, "/v1/health");
    }

    public Map<String, Object> metrics(NodeView node) {
        return get(node, "/v1/metrics");
    }

    public Map<String, Object> createJob(NodeView node, Map<String, Object> body) {
        return post(node, "/v1/jobs", body, 30);
    }

    public Map<String, Object> job(NodeView node, String jobId) {
        return get(node, "/v1/jobs/" + encode(jobId));
    }

    public Map<String, Object> cancelJob(NodeView node, String jobId) {
        return post(node, "/v1/jobs/" + encode(jobId) + "/cancel", Map.of(), 30);
    }

    public Map<String, Object> initUpload(NodeView node, String path, long size, String mode, boolean overwrite) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("path", path);
        body.put("size", size);
        body.put("mode", mode);
        body.put("overwrite", overwrite);
        return post(node, "/v1/files/uploads", body, 30);
    }

    public Map<String, Object> uploadChunk(NodeView node, String uploadId, long offset, byte[] chunk, String sha256) {
        return send(node, "POST", "/v1/files/uploads/" + encode(uploadId)
                        + "/chunks?offset=" + offset, chunk, Map.of("X-Zenvis-Chunk-Sha256", sha256), 120);
    }

    public Map<String, Object> completeUpload(NodeView node, String uploadId) {
        return post(node, "/v1/files/uploads/" + encode(uploadId) + "/complete", Map.of(), 60);
    }

    public Map<String, Object> uploadStatus(NodeView node, String uploadId) {
        return get(node, "/v1/files/uploads/" + encode(uploadId));
    }

    public Map<String, Object> createShell(NodeView node, int cols, int rows) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("cols", cols);
        body.put("rows", rows);
        return post(node, "/v1/shell/sessions", body, 30);
    }

    public Map<String, Object> shellInput(NodeView node, String sessionId, byte[] data) {
        Map<String, Object> body = Map.of("data_base64", Base64.getEncoder().encodeToString(data));
        return post(node, "/v1/shell/sessions/" + encode(sessionId) + "/input", body, 30);
    }

    public Map<String, Object> shellOutput(NodeView node, String sessionId, long cursor, int waitMillis) {
        return get(node, "/v1/shell/sessions/" + encode(sessionId) + "/output?cursor=" + cursor
                + "&wait_ms=" + waitMillis, 40);
    }

    public Map<String, Object> shellResize(NodeView node, String sessionId, int cols, int rows) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("cols", cols);
        body.put("rows", rows);
        return post(node, "/v1/shell/sessions/" + encode(sessionId) + "/resize", body, 30);
    }

    public Map<String, Object> shellClose(NodeView node, String sessionId) {
        return post(node, "/v1/shell/sessions/" + encode(sessionId) + "/close", Map.of(), 30);
    }

    private Map<String, Object> get(NodeView node, String path) {
        return get(node, path, 30);
    }

    private Map<String, Object> get(NodeView node, String path, int timeoutSeconds) {
        return send(node, "GET", path, new byte[0], Map.of(), timeoutSeconds);
    }

    private Map<String, Object> post(NodeView node, String path, Map<String, Object> body, int timeoutSeconds) {
        return send(node, "POST", path, JsonSupport.write(body).getBytes(StandardCharsets.UTF_8),
                Map.of("Content-Type", "application/json; charset=utf-8"), timeoutSeconds);
    }

    private Map<String, Object> send(NodeView node, String method, String path, byte[] body,
                                     Map<String, String> extraHeaders, int timeoutSeconds) {
        com.coolxer.plugin.node.manager.util.Ed25519Keys keys = credentials.signer(node.id());
        if (keys == null) {
            throw new AgentClientException("节点未配置签名密钥：请在节点详情生成密钥，"
                    + "并把公钥/Key ID 填入 Agent 的 platform_public_keys", false);
        }
        URI base = baseUri(node);
        URI uri = base.resolve(path);
        if (!"http".equalsIgnoreCase(uri.getScheme()) && !"https".equalsIgnoreCase(uri.getScheme())) {
            throw new AgentClientException("Agent 地址仅支持 http/https", false);
        }
        String canonicalPath = uri.getRawPath() + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
        String timestamp = String.valueOf(Instant.now().getEpochSecond());
        String nonce = UUID.randomUUID().toString();
        String bodyHash = sha256Hex(body);
        String canonical = String.join("\n", method, canonicalPath, timestamp, nonce, bodyHash, node.agentId());
        byte[] signature = keys.sign(canonical);
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(timeoutSeconds))
                .header("X-Zenvis-Key-Id", keys.keyId())
                .header("X-Zenvis-Node-Id", node.agentId())
                .header("X-Zenvis-Timestamp", timestamp)
                .header("X-Zenvis-Nonce", nonce)
                .header("X-Zenvis-Body-Sha256", bodyHash)
                .header("X-Zenvis-Signature", Base64.getEncoder().encodeToString(signature));
        extraHeaders.forEach(builder::header);
        if ("GET".equals(method)) {
            builder.GET();
        } else {
            builder.method(method, body.length == 0
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofByteArray(body));
        }
        try {
            HttpResponse<byte[]> response = client(node).send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
            Map<String, Object> envelope = parseEnvelope(response.body());
            int protocolStatus = number(envelope.get("status"));
            if (response.statusCode() < 200 || response.statusCode() >= 300 || protocolStatus != 0) {
                String message = envelope.get("msg") == null ? "" : String.valueOf(envelope.get("msg"));
                throw new AgentClientException("Agent 请求失败（HTTP " + response.statusCode()
                        + (message.isBlank() ? "" : "：" + safe(message)) + "）", false);
            }
            Object data = envelope.get("data");
            if (data instanceof Map<?, ?> map) {
                Map<String, Object> result = new LinkedHashMap<>();
                map.forEach((key, value) -> result.put(String.valueOf(key), value));
                return result;
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("value", data);
            return result;
        } catch (AgentClientException exception) {
            throw exception;
        } catch (java.net.http.HttpTimeoutException exception) {
            throw new AgentClientException("Agent 请求超时", true);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AgentClientException("Agent 请求被中断", false);
        } catch (Exception exception) {
            LOG.warn("Agent 请求失败 {} {}: {}", method, uri, exception.getMessage());
            throw new AgentClientException("无法连接 Agent，请检查地址、网络和白名单", false);
        }
    }

    private Map<String, Object> parseEnvelope(byte[] body) {
        try {
            return JsonSupport.mapper().readValue(body, JsonSupport.mapper().getTypeFactory()
                    .constructMapType(Map.class, String.class, Object.class));
        } catch (Exception exception) {
            return Map.of("status", 500, "msg", "Agent 返回了无法解析的响应");
        }
    }

    private URI baseUri(NodeView node) {
        String value = node.agentUrl() == null ? "" : node.agentUrl().trim();
        if (!value.endsWith("/")) {
            value = value + "/";
        }
        try {
            return URI.create(value);
        } catch (IllegalArgumentException exception) {
            throw new AgentClientException("Agent 地址格式不合法", false);
        }
    }

    private HttpClient client(NodeView node) {
        return node.tlsSkipVerify() ? insecureClient : secureClient;
    }

    private static String sha256Hex(byte[] body) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        } catch (Exception exception) {
            throw new IllegalStateException("无法计算请求摘要", exception);
        }
    }

    private static String encode(String value) {
        return java.net.URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    private static int number(Object value) {
        return value instanceof Number number ? number.intValue()
                : value == null ? 0 : Integer.parseInt(String.valueOf(value));
    }

    private static String safe(String value) {
        return value.length() > 300 ? value.substring(0, 300) : value;
    }

    private static SSLContext insecureSslContext() {
        try {
            TrustManager[] trustAll = new TrustManager[]{new X509TrustManager() {
                @Override
                public void checkClientTrusted(X509Certificate[] chain, String authType) {
                }

                @Override
                public void checkServerTrusted(X509Certificate[] chain, String authType) {
                }

                @Override
                public X509Certificate[] getAcceptedIssuers() {
                    return new X509Certificate[0];
                }
            }};
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, trustAll, new SecureRandom());
            return context;
        } catch (Exception exception) {
            throw new IllegalStateException("无法初始化 TLS 客户端", exception);
        }
    }
}
