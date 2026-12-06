package com.coolxer.plugin.node.manager.service;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ExternalBaseUrlResolverTest {

    @Test
    void usesConfiguredBaseFirst() {
        MockHttpServletRequest request = request();
        request.addHeader("Host", "127.0.0.1:8080");

        assertEquals("https://public.example.com:8443",
                ExternalBaseUrlResolver.resolve(request, "https://public.example.com:8443/"));
    }

    @Test
    void usesForwardedHeaders() {
        MockHttpServletRequest request = request();
        request.addHeader("Host", "127.0.0.1:8080");
        request.addHeader("X-Forwarded-Proto", "https");
        request.addHeader("X-Forwarded-Host", "platform.example.com");
        request.addHeader("X-Forwarded-Port", "8443");

        assertEquals("https://platform.example.com:8443",
                ExternalBaseUrlResolver.resolve(request, null));
    }

    @Test
    void usesStandardsForwardedHeader() {
        MockHttpServletRequest request = request();
        request.addHeader("Host", "127.0.0.1:8080");
        request.addHeader("Forwarded", "for=192.0.2.10;proto=https;host=platform.example.com:9443");

        assertEquals("https://platform.example.com:9443",
                ExternalBaseUrlResolver.resolve(request, null));
    }

    @Test
    void usesRefererWhenHostIsLoopback() {
        MockHttpServletRequest request = request();
        request.addHeader("Host", "127.0.0.1:8080");
        request.addHeader("Referer", "http://192.168.1.10:9000/zenvis/node-manager");

        assertEquals("http://192.168.1.10:9000",
                ExternalBaseUrlResolver.resolve(request, null));
    }

    @Test
    void keepsLoopbackHostWhenRefererIsAlsoLoopback() {
        MockHttpServletRequest request = request();
        request.addHeader("Host", "127.0.0.1:8080");
        request.addHeader("Referer", "http://localhost:5173/zenvis/node-manager");

        assertEquals("http://127.0.0.1:8080",
                ExternalBaseUrlResolver.resolve(request, null));
    }

    @Test
    void prefersPublicHostOverReferer() {
        MockHttpServletRequest request = request();
        request.addHeader("Host", "platform.example.com");
        request.addHeader("Referer", "http://untrusted.example.com/zenvis");

        assertEquals("http://platform.example.com",
                ExternalBaseUrlResolver.resolve(request, null));
    }

    @Test
    void keepsIpv6HostAndPort() {
        MockHttpServletRequest request = request();
        request.addHeader("Host", "[2001:db8::1]:8080");

        assertEquals("http://[2001:db8::1]:8080",
                ExternalBaseUrlResolver.resolve(request, null));
    }

    @Test
    void normalizesConfiguredIpv6Base() {
        assertEquals("http://[::1]:8080",
                ExternalBaseUrlResolver.normalizeConfiguredBase("http://[::1]:8080"));
    }

    @Test
    void omitsDefaultHttpsPort() {
        MockHttpServletRequest request = request();
        request.addHeader("X-Forwarded-Proto", "https");
        request.addHeader("X-Forwarded-Host", "platform.example.com");
        request.addHeader("X-Forwarded-Port", "443");

        assertEquals("https://platform.example.com",
                ExternalBaseUrlResolver.resolve(request, null));
    }

    @Test
    void fallsBackToServerAddress() {
        MockHttpServletRequest request = request();
        request.setServerName("10.0.0.5");
        request.setServerPort(8080);

        assertEquals("http://10.0.0.5:8080",
                ExternalBaseUrlResolver.resolve(request, null));
    }

    @Test
    void fallsBackWhenConfiguredBaseIsInvalid() {
        MockHttpServletRequest request = request();
        request.addHeader("Host", "platform.example.com:8080");

        assertEquals("http://platform.example.com:8080",
                ExternalBaseUrlResolver.resolve(request, "http://platform.example.com/zenvis"));
    }

    @Test
    void rejectsConfiguredBaseWithPath() {
        assertThrows(IllegalArgumentException.class,
                () -> ExternalBaseUrlResolver.normalizeConfiguredBase("http://platform.example.com/zenvis"));
        assertThrows(IllegalArgumentException.class,
                () -> ExternalBaseUrlResolver.normalizeConfiguredBase("ftp://platform.example.com"));
    }

    private MockHttpServletRequest request() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setScheme("http");
        request.setServerName("127.0.0.1");
        request.setServerPort(8080);
        return request;
    }
}
