package com.coolxer.plugin.node.manager.controller;

import com.coolxer.plugin.node.manager.api.ResponseWrap;
import com.coolxer.plugin.node.manager.model.ApiModels.MetricPoint;
import com.coolxer.plugin.node.manager.model.ApiModels.OverviewView;
import com.coolxer.plugin.node.manager.service.NodeService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class MonitorController {

    private final NodeService service;

    public MonitorController(NodeService service) {
        this.service = service;
    }

    @GetMapping("/nodes/{id}/metrics")
    public ResponseWrap<List<MetricPoint>> metrics(@PathVariable("id") long id,
                                                   @RequestParam(value = "hours", defaultValue = "24") int hours) {
        return ResponseWrap.success(service.metrics(id, hours));
    }

    @GetMapping("/overview")
    public ResponseWrap<OverviewView> overview() {
        return ResponseWrap.success(service.overview());
    }

    @GetMapping("/overview/metrics")
    public ResponseWrap<List<MetricPoint>> overviewMetrics(
            @RequestParam(value = "hours", defaultValue = "24") int hours) {
        return ResponseWrap.success(service.clusterMetrics(hours));
    }
}
