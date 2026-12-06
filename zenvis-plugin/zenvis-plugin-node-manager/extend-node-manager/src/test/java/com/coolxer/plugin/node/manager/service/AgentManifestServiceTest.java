package com.coolxer.plugin.node.manager.service;

import com.coolxer.plugin.node.manager.model.ApiModels.AgentBinary;
import com.coolxer.plugin.node.manager.model.ApiModels.AgentManifest;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentManifestServiceTest {

    @Test
    void macInstallCommandsStartLaunchdService() {
        AgentManifest manifest = service().manifest(new MockHttpServletRequest());

        for (AgentBinary binary : manifest.binaries()) {
            if ("darwin".equals(binary.os())) {
                assertTrue(binary.installCommand()
                                .contains("sudo launchctl kickstart -k system/com.coolxer.znm-agent"),
                        "missing launchctl start for darwin/" + binary.arch());
                assertFalse(binary.installCommand().contains("sudo ./znm-agent start"),
                        "darwin/" + binary.arch() + " must not use the generic start command");
            }
            if ("linux".equals(binary.os())) {
                assertTrue(binary.installCommand().contains("sudo ./znm-agent start"),
                        "missing generic start for linux/" + binary.arch());
            }
        }
    }

    @Test
    void deployCommandsFillAllParameters() {
        List<AgentBinary> binaries = service().binaries(new MockHttpServletRequest(),
                "node01", "0.0.0.0/0", "PUBKEY", true);
        assertEquals(5, binaries.size());

        AgentBinary linux = binary(binaries, "linux", "amd64");
        assertTrue(linux.installCommand().contains("--agent-id 'node01'"));
        assertTrue(linux.installCommand().contains("--allow '0.0.0.0/0'"));
        assertTrue(linux.installCommand().contains("--platform-public-key 'PUBKEY'"));
        assertTrue(linux.installCommand().contains("--force"));
        assertTrue(linux.installCommand().contains("sudo ./znm-agent start"));

        AgentBinary mac = binary(binaries, "darwin", "arm64");
        assertTrue(mac.installCommand()
                .contains("sudo launchctl kickstart -k system/com.coolxer.znm-agent"));
        assertFalse(mac.installCommand().contains("sudo ./znm-agent start"));

        AgentBinary windows = binary(binaries, "windows", "amd64");
        assertTrue(windows.installCommand().contains("curl.exe"));
        assertTrue(windows.installCommand().contains("--allow \"0.0.0.0/0\""));
        assertTrue(windows.installCommand().contains("--force"));
        assertTrue(windows.installCommand().contains(".\\znm-agent.exe start"));
    }

    @Test
    void manifestCommandsKeepPlaceholdersAndDoNotForce() {
        AgentManifest manifest = service().manifest(new MockHttpServletRequest());
        for (AgentBinary binary : manifest.binaries()) {
            assertTrue(binary.installCommand().contains("<节点ID>"));
            assertFalse(binary.installCommand().contains("--force"));
        }
    }

    @Test
    void posixAgentIdIsShellQuoted() {
        AgentBinary linux = binary(service().binaries(new MockHttpServletRequest(),
                "o'neil", "0.0.0.0/0", "PUBKEY", true), "linux", "amd64");
        assertTrue(linux.installCommand().contains("--agent-id 'o'\\''neil'"));
    }

    private static AgentBinary binary(List<AgentBinary> binaries, String os, String arch) {
        return binaries.stream()
                .filter(binary -> os.equals(binary.os()) && arch.equals(binary.arch()))
                .findFirst()
                .orElseThrow();
    }

    private static AgentManifestService service() {
        SettingsService settings = new SettingsService(null) {
            @Override
            public String publicBaseUrl() {
                return "http://platform.example:8080";
            }
        };
        return new AgentManifestService(settings);
    }
}
