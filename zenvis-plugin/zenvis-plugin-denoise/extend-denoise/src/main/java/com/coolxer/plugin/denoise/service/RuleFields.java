package com.coolxer.plugin.denoise.service;

import java.util.LinkedHashSet;
import java.util.Set;

public final class RuleFields {

    public static final Set<String> CONDITION_FIELDS = Set.of(
            "event_uid", "source_id", "source_name", "product", "vendor", "log_type",
            "event_id", "event_time", "received_at", "severity", "category", "rule_id",
            "rule_name", "attack_stage", "src_ip", "src_port", "dst_ip", "dst_port",
            "user_name", "host_name", "asset_id", "asset_criticality", "action",
            "outcome", "handling_status", "confidence", "message", "fingerprint");

    public static final Set<String> GROUP_FIELDS = new LinkedHashSet<>(Set.of(
            "source_id", "source_name", "product", "vendor", "log_type", "event_id",
            "severity", "category", "rule_id", "rule_name", "attack_stage", "src_ip",
            "dst_ip", "user_name", "host_name", "asset_id", "asset_criticality",
            "action", "outcome"));

    private RuleFields() {
    }
}
