package com.coolxer.plugin.node.manager.service;

import com.coolxer.plugin.node.manager.model.ApiModels.AgentBinary;
import com.coolxer.plugin.node.manager.model.ApiModels.AgentManifest;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class AgentManifestService {

    private static final String VERSION = "1.2.0";
    private static final String DOWNLOAD_PATH =
            "/zenvis/html-page/com.coolxer.plugin.node.manager/node-manager/downloads/";

    private static final String CN_PLACEHOLDER_CIDR = "<平台出口CIDR>";
    private static final String CN_PLACEHOLDER_KEY = "<公钥>";

    public AgentManifest manifest(HttpServletRequest request) {
        String absoluteDownloads = externalBase(request) + DOWNLOAD_PATH;
        String download = "curl -fsSL -o znm-agent "
                + "\"" + absoluteDownloads + "%s\"";
        List<AgentBinary> binaries = List.of(
                new AgentBinary("linux", "amd64", "znm-agent-linux-amd64", absoluteDownloads + "znm-agent-linux-amd64",
                        String.format(download + " && chmod +x znm-agent"
                                + " && sudo ./znm-agent init --allow %s --platform-public-key '%s'"
                                + " && sudo ./znm-agent install && sudo znm-agent start",
                        "znm-agent-linux-amd64", CN_PLACEHOLDER_CIDR, CN_PLACEHOLDER_KEY)),
                new AgentBinary("linux", "arm64", "znm-agent-linux-arm64", absoluteDownloads + "znm-agent-linux-arm64",
                        String.format(download + " && chmod +x znm-agent"
                                + " && sudo ./znm-agent init --allow %s --platform-public-key '%s'"
                                + " && sudo ./znm-agent install && sudo znm-agent start",
                        "znm-agent-linux-arm64", CN_PLACEHOLDER_CIDR, CN_PLACEHOLDER_KEY)),
                new AgentBinary("windows", "amd64", "znm-agent-windows-amd64.exe",
                        absoluteDownloads + "znm-agent-windows-amd64.exe",
                        String.format("curl -fsSL -o znm-agent.exe \"%s\""
                                        + " && .\\znm-agent.exe init --allow %s --platform-public-key '%s'"
                                        + " && .\\znm-agent.exe install",
                                absoluteDownloads + "znm-agent-windows-amd64.exe", CN_PLACEHOLDER_CIDR, CN_PLACEHOLDER_KEY)),
                new AgentBinary("darwin", "amd64", "znm-agent-darwin-amd64", absoluteDownloads + "znm-agent-darwin-amd64",
                        String.format(download + " && chmod +x znm-agent"
                                + " && sudo ./znm-agent init --allow %s --platform-public-key '%s'"
                                + " && sudo ./znm-agent install && sudo znm-agent start",
                        "znm-agent-darwin-amd64", CN_PLACEHOLDER_CIDR, CN_PLACEHOLDER_KEY)),
                new AgentBinary("darwin", "arm64", "znm-agent-darwin-arm64", absoluteDownloads + "znm-agent-darwin-arm64",
                        String.format(download + " && chmod +x znm-agent"
                                + " && sudo ./znm-agent init --allow %s --platform-public-key '%s'"
                                + " && sudo ./znm-agent install && sudo znm-agent start",
                        "znm-agent-darwin-arm64", CN_PLACEHOLDER_CIDR, CN_PLACEHOLDER_KEY)));
        return new AgentManifest(VERSION, "1", binaries, absoluteDownloads + "SHA256SUMS",
                configTemplate());
    }

    private String configTemplate() {
        return """
                listen: 0.0.0.0:18471
                agent_id: "<在平台创建节点时填写的 agent_id>"
                data_dir: /var/lib/znm-agent
                platform_public_keys:
                  # 在平台“节点管理 → 详情 → 签名密钥”中生成，复制 Key ID 与公钥填到这里。
                  # 支持多项，便于轮换；修改后需重启 Agent（Linux/macOS 可 HUP 重载）。
                  - key_id: "<节点签名 Key ID>"
                    public_key: "<节点签名公钥 Base64>"
                security:
                  # 这里填写平台访问 Agent 时使用的源 IP/CIDR，不是 Agent 自身 IP。
                  allowed_source_cidrs:
                    - 203.0.113.10/32
                  trust_proxy_headers: false
                  trusted_proxy_cidrs: []
                  allowed_file_roots:
                    - /data/znm-files
                jobs:
                  concurrency: 8
                  default_timeout_seconds: 300
                  max_timeout_seconds: 3600
                  max_output_bytes: 1048576
                shell:
                  enabled: true
                  max_sessions: 4
                  idle_timeout_seconds: 900
                files:
                  max_upload_bytes: 5368709120
                  chunk_bytes: 8388608
                tls:
                  cert_file: ""
                  key_file: ""
                """;
    }

    private String externalBase(HttpServletRequest request) {
        String proto = request.getHeader("X-Forwarded-Proto");
        if (proto == null || proto.isBlank()) {
            proto = request.getScheme();
        }
        String host = request.getHeader("X-Forwarded-Host");
        if (host == null || host.isBlank()) {
            host = request.getHeader("Host");
        }
        if (host == null || host.isBlank()) {
            host = request.getServerName();
            int port = request.getServerPort();
            if ((port != 80 && "http".equalsIgnoreCase(proto)) || (port != 443 && "https".equalsIgnoreCase(proto))) {
                host = host + ":" + port;
            }
        }
        return proto + "://" + host;
    }

}
