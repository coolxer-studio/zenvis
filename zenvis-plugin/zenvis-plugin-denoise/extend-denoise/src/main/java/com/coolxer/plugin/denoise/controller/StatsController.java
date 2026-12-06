package com.coolxer.plugin.denoise.controller;

import com.coolxer.plugin.denoise.api.ResponseWrap;
import com.coolxer.plugin.denoise.model.ApiModels.OverviewStats;
import com.coolxer.plugin.denoise.model.ApiModels.PriorityPoint;
import com.coolxer.plugin.denoise.model.ApiModels.SourcePoint;
import com.coolxer.plugin.denoise.model.ApiModels.TrendPoint;
import com.coolxer.plugin.denoise.service.QueryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/stats")
public class StatsController {

    private final QueryService queryService;

    public StatsController(QueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping("/overview")
    public ResponseWrap<OverviewStats> overview(
            @RequestParam(value = "from", required = false) String from,
            @RequestParam(value = "to", required = false) String to) {
        return ResponseWrap.success(queryService.overview(from, to));
    }

    @GetMapping("/trend")
    public ResponseWrap<List<TrendPoint>> trend(
            @RequestParam(value = "from", required = false) String from,
            @RequestParam(value = "to", required = false) String to) {
        return ResponseWrap.success(queryService.trend(from, to));
    }

    @GetMapping("/priority-distribution")
    public ResponseWrap<List<PriorityPoint>> priorityDistribution(
            @RequestParam(value = "from", required = false) String from,
            @RequestParam(value = "to", required = false) String to) {
        return ResponseWrap.success(queryService.priorityDistribution(from, to));
    }

    @GetMapping("/sources")
    public ResponseWrap<List<SourcePoint>> sources(
            @RequestParam(value = "from", required = false) String from,
            @RequestParam(value = "to", required = false) String to,
            @RequestParam(value = "limit", defaultValue = "20") int limit) {
        return ResponseWrap.success(queryService.sources(from, to, limit));
    }
}
