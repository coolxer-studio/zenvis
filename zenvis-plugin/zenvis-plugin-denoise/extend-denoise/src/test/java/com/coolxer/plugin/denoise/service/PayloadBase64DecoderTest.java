package com.coolxer.plugin.denoise.service;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PayloadBase64DecoderTest {

    private final PayloadBase64Decoder decoder = new PayloadBase64Decoder();

    @Test
    void decodesGoldenControlledEventPayloadAsIrcRegistrationEvidence() {
        // event_id=201010120260723235959086716
        String payload = "RUgAbe6DQAA7Ble+J5BTTjNPStSaAAG7BbxQAviZQThQGAH1KCYAAE5JQ0sg"
                + "QVMtZjUzNTZjY2I1MC1yb290ClVTRVIgQWFyY2g2NCBsb2NhbGhvc3QgbG9j"
                + "YWxob3N0IDpmNTM1NmNjYjUwCg==";

        PayloadBase64Decoder.DecodeResponse response = decoder.decode(List.of(payload));

        assertThat(response.decodedCount()).isEqualTo(1);
        assertThat(response.failedCount()).isZero();
        assertThat(response.segments().get(0).mediaHint()).isEqualTo("ip-packet");
        assertThat(response.segments().get(0).textPreview())
                .contains("NICK AS-f5356ccb50-root")
                .contains("USER Aarch64 localhost localhost :f5356ccb50");
    }

    @Test
    void decodesHttpPayloadAndWhitespaceWrappedDataUri() {
        String encoded = Base64.getEncoder().encodeToString(
                "GET /beacon?id=42 HTTP/1.1\r\nHost: c2.example.test\r\n\r\n"
                        .getBytes(StandardCharsets.UTF_8));
        String payload = "data:text/plain;base64,\n" + encoded.substring(0, 12) + " \n" + encoded.substring(12);

        PayloadBase64Decoder.DecodeResponse response = decoder.decode(List.of(payload));

        assertThat(response.decodedCount()).isEqualTo(1);
        assertThat(response.failedCount()).isZero();
        assertThat(response.segments().get(0).contentKind()).isEqualTo("text");
        assertThat(response.segments().get(0).mediaHint()).isEqualTo("http-request");
        assertThat(response.segments().get(0).textPreview()).contains("Host: c2.example.test");
        assertThat(response.segments().get(0).sha256()).hasSize(64);
    }

    @Test
    void decodesCommaSeparatedRequestAndResponsePayloads() {
        String payload = "R0VUIC9idHcvMDAwMS81IEhUVFAvMS4xDQpIb3N0OiBleGFtcGxlLnRlc3QNCg0K,"
                + "SFRUUC8xLjEgMjAwIE9LDQpDb250ZW50LVR5cGU6IGFwcGxpY2F0aW9uL2pzb24NCg0K"
                + "eyJvayI6dHJ1ZX0=";

        PayloadBase64Decoder.DecodeResponse response = decoder.decode(List.of(payload));

        assertThat(response.requestedCount()).isEqualTo(1);
        assertThat(response.processedCount()).isEqualTo(2);
        assertThat(response.decodedCount()).isEqualTo(2);
        assertThat(response.failedCount()).isZero();
        assertThat(response.segments()).extracting(PayloadBase64Decoder.DecodedSegment::mediaHint)
                .containsExactly("http-request", "http-response");
        assertThat(response.segments()).extracting(PayloadBase64Decoder.DecodedSegment::textPreview)
                .containsExactly(
                        "GET /btw/0001/5 HTTP/1.1\r\nHost: example.test\r\n\r\n",
                        "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n\r\n{\"ok\":true}"
                );
    }

    @Test
    void decodesUrlSafePayloadWithoutPadding() {
        String payload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(new byte[]{(byte) 0xfb, (byte) 0xff, 0x01});

        PayloadBase64Decoder.DecodeResponse response = decoder.decode(List.of(payload));

        assertThat(response.segments().get(0).status()).isEqualTo("decoded");
        assertThat(response.segments().get(0).encoding()).isEqualTo("url-safe");
        assertThat(response.segments().get(0).contentKind()).isEqualTo("binary");
        assertThat(response.segments().get(0).textPreview()).isEqualTo("\u00fb\u00ff\u0001");
        assertThat(response.segments().get(0).hexPrefix()).isEqualTo("fbff01");
        assertThat(response.segments().get(0).previewTruncated()).isFalse();
    }

    @Test
    void identifiesPeElfZipGzipPdfAndIpPayloads() {
        List<byte[]> signatures = List.of(
                new byte[]{'M', 'Z', 0, 1},
                new byte[]{0x7f, 'E', 'L', 'F', 0},
                new byte[]{'P', 'K', 0x03, 0x04, 0},
                new byte[]{0x1f, (byte) 0x8b, 0},
                new byte[]{'%', 'P', 'D', 'F', 0},
                new byte[]{0x45, 0, 0, 20}
        );

        List<String> hints = signatures.stream()
                .map(Base64.getEncoder()::encodeToString)
                .map(value -> decoder.decode(List.of(value)).segments().get(0).mediaHint())
                .toList();

        assertThat(hints).containsExactly("windows-pe", "elf", "zip", "gzip", "pdf", "ip-packet");
    }

    @Test
    void reportsEmptyAndInvalidPayloads() {
        PayloadBase64Decoder.DecodeResponse response = decoder.decode(List.of(" ", "not base64!"));

        assertThat(response.truncated()).isFalse();
        assertThat(response.processedCount()).isEqualTo(2);
        assertThat(response.segments()).extracting(PayloadBase64Decoder.DecodedSegment::status)
                .containsExactly("empty", "invalid_base64");
    }

    @Test
    void decodesAllSegmentsAndReturnsTheCompleteStringWithoutLimits() {
        String completeText = "完整载荷-".repeat(5_000);
        String completePayload = Base64.getEncoder()
                .encodeToString(completeText.getBytes(StandardCharsets.UTF_8));
        List<String> payloads = new java.util.ArrayList<>();
        for (int index = 0; index < 40; index++) {
            payloads.add("QQ==");
        }
        payloads.add(completePayload);

        PayloadBase64Decoder.DecodeResponse response = decoder.decode(payloads);

        assertThat(response.truncated()).isFalse();
        assertThat(response.processedCount()).isEqualTo(payloads.size());
        assertThat(response.decodedCount()).isEqualTo(payloads.size());
        assertThat(response.failedCount()).isZero();
        assertThat(response.segments().get(40).textPreview()).isEqualTo(completeText);
        assertThat(response.segments().get(40).previewTruncated()).isFalse();
    }
}
