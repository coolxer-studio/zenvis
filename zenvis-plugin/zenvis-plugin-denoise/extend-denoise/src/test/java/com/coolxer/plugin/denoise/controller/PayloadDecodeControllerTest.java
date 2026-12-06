package com.coolxer.plugin.denoise.controller;

import com.coolxer.plugin.denoise.service.PayloadBase64Decoder.DecodeRequest;
import com.coolxer.plugin.denoise.service.PayloadBase64Decoder.DecodeResponse;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PayloadDecodeControllerTest {

    private final PayloadDecodeController controller = new PayloadDecodeController();

    @Test
    void decodesStandardAndUrlSafePayloads() {
        String standard = Base64.getEncoder()
                .encodeToString("hello-http".getBytes(StandardCharsets.UTF_8));
        String urlSafe = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(new byte[]{(byte) 0xfb, (byte) 0xff, 0x01});

        DecodeResponse response = controller.decode(new DecodeRequest(List.of(standard, urlSafe)));

        assertThat(response.requestedCount()).isEqualTo(2);
        assertThat(response.decodedCount()).isEqualTo(2);
        assertThat(response.failedCount()).isZero();
        assertThat(response.truncated()).isFalse();
        assertThat(response.segments()).extracting(segment -> segment.encoding())
                .containsExactly("standard", "url-safe");
    }

    @Test
    void expandsCommaSeparatedPayloads() {
        String payload = "R0VUIC9idHcvMDAwMS81IEhUVFAvMS4xDQpIb3N0OiBleGFtcGxlLnRlc3QNCg0K,"
                + "SFRUUC8xLjEgMjAwIE9LDQpDb250ZW50LVR5cGU6IGFwcGxpY2F0aW9uL2pzb24NCg0K"
                + "eyJvayI6dHJ1ZX0=";

        DecodeResponse response = controller.decode(new DecodeRequest(List.of(payload)));

        assertThat(response.requestedCount()).isEqualTo(1);
        assertThat(response.processedCount()).isEqualTo(2);
        assertThat(response.decodedCount()).isEqualTo(2);
        assertThat(response.failedCount()).isZero();
    }

    @Test
    void treatsMissingRequestAsEmpty() {
        DecodeResponse nullResponse = controller.decode(null);
        DecodeResponse emptyResponse = controller.decode(new DecodeRequest(List.of()));

        assertThat(nullResponse.requestedCount()).isZero();
        assertThat(nullResponse.processedCount()).isZero();
        assertThat(nullResponse.segments()).isEmpty();
        assertThat(emptyResponse.segments()).isEmpty();
    }

    @Test
    void reportsInvalidPayloadWithoutExecutingIt() {
        DecodeResponse response = controller.decode(new DecodeRequest(List.of("not base64!")));

        assertThat(response.failedCount()).isEqualTo(1);
        assertThat(response.segments().get(0).status()).isEqualTo("invalid_base64");
        assertThat(response.segments().get(0).textPreview()).isNull();
    }

    @Test
    void returnsCompleteLongTextWithoutTruncation() {
        String completeText = "denoise-payload-".repeat(4_000);
        String payload = Base64.getEncoder()
                .encodeToString(completeText.getBytes(StandardCharsets.UTF_8));

        DecodeResponse response = controller.decode(new DecodeRequest(List.of(payload)));

        assertThat(response.truncated()).isFalse();
        assertThat(response.segments().get(0).textPreview()).isEqualTo(completeText);
        assertThat(response.segments().get(0).previewTruncated()).isFalse();
    }
}
