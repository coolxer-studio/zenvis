package com.coolxer.plugin.denoise.controller;

import com.coolxer.plugin.denoise.api.PageData;
import com.coolxer.plugin.denoise.api.ResponseWrap;
import com.coolxer.plugin.denoise.model.ApiModels.DecisionView;
import com.coolxer.plugin.denoise.service.QueryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/suppressions")
public class SuppressionController {

    private final QueryService queryService;

    public SuppressionController(QueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping
    public ResponseWrap<PageData<DecisionView>> list(
            @RequestParam(value = "from", required = false) String from,
            @RequestParam(value = "to", required = false) String to,
            @RequestParam(value = "source_id", required = false) String sourceId,
            @RequestParam(value = "static_decision", required = false) String staticDecision,
            @RequestParam(value = "static_rule_id", required = false) Long staticRuleId,
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "perPage", defaultValue = "20") int perPage) {
        return ResponseWrap.success(queryService.suppressions(from, to, sourceId, staticDecision,
                staticRuleId, keyword, page, perPage));
    }
}
