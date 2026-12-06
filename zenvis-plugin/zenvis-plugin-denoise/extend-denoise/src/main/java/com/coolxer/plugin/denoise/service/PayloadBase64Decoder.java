package com.coolxer.plugin.denoise.service;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Deterministic, complete Base64 decoding for untrusted network payload evidence.
 */
public final class PayloadBase64Decoder {

    private static final Pattern STANDARD_BASE64 = Pattern.compile("[A-Za-z0-9+/]*={0,2}");
    private static final Pattern URL_SAFE_BASE64 = Pattern.compile("[A-Za-z0-9_-]*={0,2}");

    public DecodeResponse decode(List<String> payloads) {
        if (payloads == null || payloads.isEmpty()) {
            return new DecodeResponse(0, 0, 0, 0, false, List.of());
        }

        List<String> expandedPayloads = expandCommaSeparatedPayloads(payloads);
        int processed = expandedPayloads.size();
        List<DecodedSegment> segments = new ArrayList<>(processed);
        int decoded = 0;
        int failed = 0;
        for (int index = 0; index < processed; index++) {
            DecodedSegment segment = decodeSegment(index, expandedPayloads.get(index));
            segments.add(segment);
            if ("decoded".equals(segment.status())) {
                decoded++;
            } else {
                failed++;
            }
        }
        return new DecodeResponse(
                payloads.size(),
                processed,
                decoded,
                failed,
                false,
                List.copyOf(segments)
        );
    }

    private List<String> expandCommaSeparatedPayloads(List<String> payloads) {
        List<String> expanded = new ArrayList<>();
        for (String payload : payloads) {
            if (payload == null || isBase64DataUri(payload)) {
                expanded.add(payload);
                continue;
            }
            String[] parts = payload.split(",", -1);
            for (String part : parts) {
                expanded.add(part);
            }
        }
        return expanded;
    }

    private boolean isBase64DataUri(String input) {
        String value = input.trim();
        return value.regionMatches(true, 0, "data:", 0, 5)
                && value.toLowerCase(Locale.ROOT).contains(";base64,");
    }

    private DecodedSegment decodeSegment(int index, String input) {
        if (input == null || input.isBlank()) {
            return failure(index, "empty", "payload 片段为空");
        }

        String normalized = normalizeInput(input);
        if (normalized.isEmpty() || normalized.length() % 4 == 1) {
            return failure(index, "invalid_base64", "不是合法的 Base64 长度");
        }

        DecodeAttempt attempt = decodeBytes(normalized);
        if (attempt == null) {
            return failure(index, "invalid_base64", "Base64 字符或填充无效");
        }
        byte[] bytes = attempt.bytes();

        String sha256 = sha256(bytes);
        String mediaHint = detectMediaHint(bytes);
        String text = decodeReadableUtf8(bytes);
        String decodedText = text != null ? text : new String(bytes, StandardCharsets.ISO_8859_1);
        if (text != null) {
            return new DecodedSegment(
                    index, "decoded", attempt.encoding(), bytes.length, sha256,
                    "text", mediaHint, decodedText, null, false, null
            );
        }

        return new DecodedSegment(
                index, "decoded", attempt.encoding(), bytes.length, sha256,
                "binary", mediaHint, decodedText,
                HexFormat.of().formatHex(bytes),
                false, null
        );
    }

    private String normalizeInput(String input) {
        String value = input.trim();
        int marker = value.toLowerCase(Locale.ROOT).indexOf(";base64,");
        if (value.regionMatches(true, 0, "data:", 0, 5) && marker >= 0) {
            value = value.substring(marker + ";base64,".length());
        }
        return value.replaceAll("\\s+", "");
    }

    private DecodeAttempt decodeBytes(String normalized) {
        String padded = addPadding(normalized);
        if (STANDARD_BASE64.matcher(normalized).matches()) {
            DecodeAttempt attempt = tryDecode(
                    normalized, padded, Base64.getDecoder(), Base64.getEncoder(), "standard");
            if (attempt != null) {
                return attempt;
            }
        }
        if (URL_SAFE_BASE64.matcher(normalized).matches()) {
            return tryDecode(normalized, padded, Base64.getUrlDecoder(), Base64.getUrlEncoder(), "url-safe");
        }
        return null;
    }

    private DecodeAttempt tryDecode(String original,
                                    String padded,
                                    Base64.Decoder decoder,
                                    Base64.Encoder encoder,
                                    String encoding) {
        try {
            byte[] bytes = decoder.decode(padded);
            String roundTrip = stripPadding(encoder.encodeToString(bytes));
            if (!roundTrip.equals(stripPadding(original))) {
                return null;
            }
            return new DecodeAttempt(bytes, encoding);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private String addPadding(String value) {
        int remainder = value.length() % 4;
        return remainder == 0 ? value : value + "=".repeat(4 - remainder);
    }

    private String stripPadding(String value) {
        int end = value.length();
        while (end > 0 && value.charAt(end - 1) == '=') {
            end--;
        }
        return value.substring(0, end);
    }

    private String decodeReadableUtf8(byte[] bytes) {
        if (bytes.length == 0) {
            return "";
        }
        try {
            String value = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
            long readable = value.chars()
                    .filter(character -> character == '\n'
                            || character == '\r'
                            || character == '\t'
                            || !Character.isISOControl(character))
                    .count();
            if (readable * 100 < value.length() * 80L) {
                return null;
            }
            return value;
        } catch (CharacterCodingException ignored) {
            return null;
        }
    }

    private String detectMediaHint(byte[] bytes) {
        if (startsWith(bytes, "MZ")) {
            return "windows-pe";
        }
        if (bytes.length >= 4 && bytes[0] == 0x7f && bytes[1] == 'E' && bytes[2] == 'L' && bytes[3] == 'F') {
            return "elf";
        }
        if (bytes.length >= 4 && bytes[0] == 'P' && bytes[1] == 'K' && bytes[2] == 0x03 && bytes[3] == 0x04) {
            return "zip";
        }
        if (bytes.length >= 2 && Byte.toUnsignedInt(bytes[0]) == 0x1f && Byte.toUnsignedInt(bytes[1]) == 0x8b) {
            return "gzip";
        }
        if (startsWith(bytes, "%PDF")) {
            return "pdf";
        }
        if (startsWith(bytes, "GET ") || startsWith(bytes, "POST ") || startsWith(bytes, "PUT ")
                || startsWith(bytes, "DELETE ") || startsWith(bytes, "HEAD ") || startsWith(bytes, "OPTIONS ")) {
            return "http-request";
        }
        if (startsWith(bytes, "HTTP/")) {
            return "http-response";
        }
        if (bytes.length > 0) {
            int version = Byte.toUnsignedInt(bytes[0]) >>> 4;
            if (version == 4 || version == 6) {
                return "ip-packet";
            }
        }
        return "unknown";
    }

    private boolean startsWith(byte[] bytes, String prefix) {
        byte[] expected = prefix.getBytes(StandardCharsets.US_ASCII);
        if (bytes.length < expected.length) {
            return false;
        }
        for (int index = 0; index < expected.length; index++) {
            if (bytes[index] != expected[index]) {
                return false;
            }
        }
        return true;
    }

    private String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 算法不可用", e);
        }
    }

    private DecodedSegment failure(int index, String status, String error) {
        return new DecodedSegment(index, status, null, 0, null, null, null, null, null, false, error);
    }

    private record DecodeAttempt(byte[] bytes, String encoding) {
    }

    public record DecodeRequest(List<String> payloads) {
    }

    public record DecodeResponse(int requestedCount,
                                 int processedCount,
                                 int decodedCount,
                                 int failedCount,
                                 boolean truncated,
                                 List<DecodedSegment> segments) {
    }

    public record DecodedSegment(int index,
                                 String status,
                                 String encoding,
                                 int byteLength,
                                 String sha256,
                                 String contentKind,
                                 String mediaHint,
                                 String textPreview,
                                 String hexPrefix,
                                 boolean previewTruncated,
                                 String error) {
    }
}
