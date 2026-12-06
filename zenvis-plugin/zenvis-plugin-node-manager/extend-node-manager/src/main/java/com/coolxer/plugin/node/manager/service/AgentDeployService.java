package com.coolxer.plugin.node.manager.service;

import com.coolxer.plugin.node.manager.model.ApiModels.AgentBinary;
import com.coolxer.plugin.node.manager.model.ApiModels.NodeDeployCommand;
import com.coolxer.plugin.node.manager.model.ApiModels.NodeDeployView;
import com.coolxer.plugin.node.manager.model.ApiModels.NodeKeyView;
import com.coolxer.plugin.node.manager.model.ApiModels.NodeView;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
public class AgentDeployService {

    static final String ALLOW_ALL_CIDRS = "0.0.0.0/0";
    static final String SECURITY_NOTE =
            "一键命令默认放行 0.0.0.0/0（宽安全模式）。安装完成后请尽快将 "
                    + "security.allowed_source_cidrs 收紧为平台出口 IP/CIDR。";

    private final NodeService nodes;
    private final NodeCredentialService credentials;
    private final AgentManifestService manifest;

    public AgentDeployService(NodeService nodes, NodeCredentialService credentials,
                              AgentManifestService manifest) {
        this.nodes = nodes;
        this.credentials = credentials;
        this.manifest = manifest;
    }

    public NodeDeployView view(long nodeId, HttpServletRequest request) {
        NodeView node = nodes.detail(nodeId);
        return buildView(node.agentId(), node.os(), node.arch(),
                credentials.view(nodeId), request, manifest);
    }

    static NodeDeployView buildView(String agentId, String os, String arch, NodeKeyView key,
                                    HttpServletRequest request, AgentManifestService manifest) {
        String keyId = key == null ? null : key.keyId();
        String publicKey = key == null ? null : key.publicKey();
        if (agentId == null || agentId.isBlank()) {
            return blocked(agentId, keyId, publicKey, "节点 agent_id 为空，无法生成部署命令");
        }
        if (publicKey == null || publicKey.isBlank()) {
            return blocked(agentId, keyId, publicKey,
                    "节点签名公钥尚未生成，请重新生成密钥后再复制部署命令");
        }

        List<AgentBinary> binaries = manifest.binaries(request, agentId, ALLOW_ALL_CIDRS, publicKey, true);
        List<NodeDeployCommand> commands = new ArrayList<>(binaries.size());
        for (AgentBinary binary : binaries) {
            boolean suggested = os != null && arch != null
                    && os.equalsIgnoreCase(binary.os()) && arch.equalsIgnoreCase(binary.arch());
            commands.add(new NodeDeployCommand(binary.os(), binary.arch(),
                    label(binary.os(), binary.arch()), binary.fileName(), binary.url(),
                    binary.installCommand(), suggested));
        }
        return new NodeDeployView(agentId, keyId, publicKey, ALLOW_ALL_CIDRS, true, null,
                SECURITY_NOTE, commands);
    }

    private static NodeDeployView blocked(String agentId, String keyId, String publicKey, String warning) {
        return new NodeDeployView(agentId, keyId, publicKey, ALLOW_ALL_CIDRS, false, warning,
                SECURITY_NOTE, List.of());
    }

    private static String label(String os, String arch) {
        return switch (os + "/" + arch) {
            case "linux/amd64" -> "Linux x86_64";
            case "linux/arm64" -> "Linux ARM64";
            case "darwin/amd64" -> "macOS Intel";
            case "darwin/arm64" -> "macOS Apple Silicon";
            case "windows/amd64" -> "Windows x64（PowerShell 7+）";
            default -> os + " " + arch;
        };
    }
}
