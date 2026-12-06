package com.coolxer.plugin.node.manager.service;

import com.coolxer.plugin.node.manager.model.ApiModels.NodeDeployCommand;
import com.coolxer.plugin.node.manager.model.ApiModels.NodeDeployView;
import com.coolxer.plugin.node.manager.model.ApiModels.NodeKeyView;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentDeployServiceTest {

    private final AgentManifestService manifest = manifest();

    @Test
    void readyNodeReturnsFiveCommandsAndMarksCurrentPlatform() {
        NodeDeployView view = AgentDeployService.buildView("node01", "darwin", "arm64",
                new NodeKeyView("key-1", "PUBKEY", "1", true),
                new MockHttpServletRequest(), manifest);

        assertTrue(view.ready());
        assertEquals("node01", view.agentId());
        assertEquals("0.0.0.0/0", view.allowedSourceCidrs());
        assertTrue(view.securityNote().contains("0.0.0.0/0"));
        assertEquals(5, view.commands().size());

        NodeDeployCommand mac = view.commands().stream()
                .filter(command -> "darwin".equals(command.os()) && "arm64".equals(command.arch()))
                .findFirst()
                .orElseThrow();
        assertEquals("macOS Apple Silicon", mac.label());
        assertTrue(mac.suggested());
        assertTrue(mac.installCommand().contains("--agent-id 'node01'"));
        assertTrue(mac.installCommand().contains("--platform-public-key 'PUBKEY'"));
        assertTrue(mac.installCommand().contains("--force"));
        assertFalse(view.commands().stream()
                .filter(command -> !"darwin".equals(command.os()) || !"arm64".equals(command.arch()))
                .anyMatch(NodeDeployCommand::suggested));
    }

    @Test
    void missingPublicKeyBlocksCommandGeneration() {
        NodeDeployView view = AgentDeployService.buildView("node01", "linux", "amd64",
                new NodeKeyView(null, null, "1", false),
                new MockHttpServletRequest(), manifest);

        assertFalse(view.ready());
        assertNotNull(view.warning());
        assertTrue(view.warning().contains("公钥"));
        assertTrue(view.commands().isEmpty());
    }

    @Test
    void blankAgentIdBlocksCommandGeneration() {
        NodeDeployView view = AgentDeployService.buildView(" ", "linux", "amd64",
                new NodeKeyView("key-1", "PUBKEY", "1", true),
                new MockHttpServletRequest(), manifest);

        assertFalse(view.ready());
        assertTrue(view.warning().contains("agent_id"));
        assertTrue(view.commands().isEmpty());
    }

    @Test
    void viewSerializesWithSnakeCaseFields() throws Exception {
        NodeDeployView view = AgentDeployService.buildView("node01", "linux", "amd64",
                new NodeKeyView("key-1", "PUBKEY", "1", true),
                new MockHttpServletRequest(), manifest);

        ObjectMapper mapper = new ObjectMapper()
                .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);
        JsonNode json = mapper.valueToTree(view);

        assertEquals("node01", json.path("agent_id").asText());
        assertTrue(json.has("allowed_source_cidrs"));
        assertTrue(json.has("security_note"));
        JsonNode first = json.path("commands").get(0);
        assertTrue(first.has("file_name"));
        assertTrue(first.has("download_url"));
        assertTrue(first.has("install_command"));
    }

    private static AgentManifestService manifest() {
        SettingsService settings = new SettingsService(null) {
            @Override
            public String publicBaseUrl() {
                return "http://platform.example:8080";
            }
        };
        return new AgentManifestService(settings);
    }
}
