package com.coolxer.plugin.node.manager.service;

import com.coolxer.plugin.node.manager.model.ApiModels.AgentBinary;
import com.coolxer.plugin.node.manager.model.ApiModels.AgentManifest;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class AgentManifestService {

    private static final String VERSION = "1.0.1";
    private static final String DOWNLOAD_PATH =
            "/zenvis/html-page/com.coolxer.plugin.node.manager/node-manager/downloads/";

    private static final String CN_PLACEHOLDER_CIDR = "<平台出口CIDR>";
    private static final String CN_PLACEHOLDER_KEY = "<公钥>";
    private static final String CN_PLACEHOLDER_AGENT_ID = "<节点ID>";

    private final SettingsService settings;

    public AgentManifestService(SettingsService settings) {
        this.settings = settings;
    }

    public AgentManifest manifest(HttpServletRequest request) {
        String absoluteDownloads = downloadBase(request);
        List<AgentBinary> binaries = binaries(absoluteDownloads, CN_PLACEHOLDER_AGENT_ID,
                CN_PLACEHOLDER_CIDR, CN_PLACEHOLDER_KEY, false);
        return new AgentManifest(VERSION, "1", binaries, absoluteDownloads + "SHA256SUMS",
                configTemplate());
    }

    public List<AgentBinary> binaries(HttpServletRequest request, String agentId, String allowedCidrs,
                                      String publicKey, boolean force) {
        return binaries(downloadBase(request), agentId, allowedCidrs, publicKey, force);
    }

    String downloadBase(HttpServletRequest request) {
        return ExternalBaseUrlResolver.resolve(request, settings.publicBaseUrl()) + DOWNLOAD_PATH;
    }

    static List<AgentBinary> binaries(String base, String agentId, String allowedCidrs,
                                      String publicKey, boolean force) {
        return List.of(
                binary(base, "linux", "amd64", "znm-agent-linux-amd64", agentId, allowedCidrs, publicKey, force),
                binary(base, "linux", "arm64", "znm-agent-linux-arm64", agentId, allowedCidrs, publicKey, force),
                binary(base, "darwin", "amd64", "znm-agent-darwin-amd64", agentId, allowedCidrs, publicKey, force),
                binary(base, "darwin", "arm64", "znm-agent-darwin-arm64", agentId, allowedCidrs, publicKey, force),
                binary(base, "windows", "amd64", "znm-agent-windows-amd64.exe", agentId, allowedCidrs, publicKey, force));
    }

    private static AgentBinary binary(String base, String os, String arch, String fileName,
                                      String agentId, String allowedCidrs, String publicKey, boolean force) {
        String url = base + fileName;
        return new AgentBinary(os, arch, fileName, url,
                installCommand(url, os, agentId, allowedCidrs, publicKey, force));
    }

    private static String installCommand(String url, String os, String agentId,
                                         String allowedCidrs, String publicKey, boolean force) {
        String forceArg = force ? " --force" : "";
        if ("windows".equals(os)) {
            return "curl.exe -fsSL -o znm-agent.exe \"" + url + "\""
                    + " && .\\znm-agent.exe init --agent-id " + windowsQuote(agentId)
                    + " --allow " + windowsQuote(allowedCidrs)
                    + " --platform-public-key " + windowsQuote(publicKey) + forceArg
                    + " && .\\znm-agent.exe install && .\\znm-agent.exe start";
        }
        String start = "darwin".equals(os)
                ? "sudo launchctl kickstart -k system/com.coolxer.znm-agent"
                : "sudo ./znm-agent start";
        return "curl -fsSL -o znm-agent \"" + url + "\""
                + " && chmod +x znm-agent"
                + " && sudo ./znm-agent init --agent-id " + shellQuote(agentId)
                + " --allow " + shellQuote(allowedCidrs)
                + " --platform-public-key " + shellQuote(publicKey) + forceArg
                + " && sudo ./znm-agent install && " + start;
    }

    private static String shellQuote(String value) {
        String raw = value == null ? "" : value;
        return "'" + raw.replace("'", "'\\''") + "'";
    }

    private static String windowsQuote(String value) {
        String raw = value == null ? "" : value;
        return "\"" + raw.replace("\"", "\"\"") + "\"";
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

}
