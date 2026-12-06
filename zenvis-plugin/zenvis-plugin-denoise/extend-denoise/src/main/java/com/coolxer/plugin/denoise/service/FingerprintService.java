package com.coolxer.plugin.denoise.service;

import com.coolxer.plugin.denoise.model.EngineModels.RawEvent;
import com.coolxer.plugin.denoise.util.Hashing;
import com.coolxer.plugin.denoise.util.JsonSupport;
import com.coolxer.plugin.denoise.util.TimeSupport;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

@Component
public class FingerprintService {

    private static final List<String> FINGERPRINT_FIELDS = List.of(
            "schema_version", "source_id", "source_name", "product", "vendor", "log_type",
            "event_id", "event_time", "severity", "category", "rule_id", "rule_name",
            "attack_stage", "src_ip", "src_port", "dst_ip", "dst_port", "user_name",
            "host_name", "asset_id", "asset_criticality", "action", "outcome",
            "handling_status", "confidence", "message", "raw_payload", "labels", "ext");

    public String fingerprint(RawEvent event) {
        StringBuilder builder = new StringBuilder();
        for (String field : FINGERPRINT_FIELDS) {
            if (builder.length() > 0) {
                builder.append('\u001e');
            }
            builder.append(field).append('=').append(normalize(field, event));
        }
        return Hashing.sha256(builder.toString());
    }

    public String resultIdForEvent(String eventUid) {
        return Hashing.sha256("EVENT|" + eventUid);
    }

    public String clusterId(String mode, long ruleId, Instant windowStart, String groupKey) {
        return Hashing.sha256(mode + "|" + ruleId + "|" + windowStart.getEpochSecond() + "|" + groupKey);
    }

    public String groupKey(String groupBy, RawEvent event) {
        StringBuilder builder = new StringBuilder();
        for (String field : groupBy.split(",")) {
            String normalized = field.trim();
            if (normalized.isEmpty()) {
                continue;
            }
            if (builder.length() > 0) {
                builder.append('|');
            }
            Object value = event.value(normalized);
            builder.append(normalized).append('=')
                    .append(Hashing.normalize(value == null ? "" : String.valueOf(value)));
        }
        return builder.toString();
    }

    private String normalize(String field, RawEvent event) {
        if ("event_time".equals(field)) {
            Instant instant = TimeSupport.parse(event.eventTime);
            return instant == null ? Hashing.normalize(event.eventTime) : instant.toString();
        }
        if ("labels".equals(field) || "ext".equals(field)) {
            String json = "labels".equals(field) ? event.labels : event.ext;
            return canonicalJson(json);
        }
        Object value = event.value(field);
        return Hashing.normalize(value == null ? "" : String.valueOf(value));
    }

    private String canonicalJson(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        try {
            return JsonSupport.canonicalJson(value);
        } catch (Exception exception) {
            return Hashing.normalize(value);
        }
    }
}
