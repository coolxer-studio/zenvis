package com.coolxer.plugin.denoise.controller;

import com.coolxer.plugin.denoise.api.PageData;
import com.coolxer.plugin.denoise.api.ResponseWrap;
import com.coolxer.plugin.denoise.model.ApiModels.RawEventView;
import com.coolxer.plugin.denoise.model.ApiModels.ResultDetail;
import com.coolxer.plugin.denoise.model.ApiModels.ResultView;
import com.coolxer.plugin.denoise.service.QueryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/results")
public class ResultQueryController {

    private final QueryService queryService;

    public ResultQueryController(QueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping
    public ResponseWrap<PageData<ResultView>> list(
            @RequestParam(value = "from", required = false) String from,
            @RequestParam(value = "to", required = false) String to,
            @RequestParam(value = "priority", required = false) String priority,
            @RequestParam(value = "result_type", required = false) String resultType,
            @RequestParam(value = "source_id", required = false) String sourceId,
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "perPage", defaultValue = "20") int perPage) {
        return ResponseWrap.success(queryService.results(from, to, priority, resultType,
                sourceId, keyword, page, perPage));
    }

    @GetMapping("/{result_id}")
    public ResponseWrap<ResultDetail> detail(
            @PathVariable("result_id") String resultId,
            @RequestParam(value = "event_limit", defaultValue = "200") int eventLimit) {
        return ResponseWrap.success(queryService.resultDetail(resultId, eventLimit));
    }

    @GetMapping("/{result_id}/events")
    public ResponseWrap<List<RawEventView>> events(
            @PathVariable("result_id") String resultId,
            @RequestParam(value = "event_limit", defaultValue = "200") int eventLimit) {
        return ResponseWrap.success(queryService.resultEvents(resultId, eventLimit));
    }
}
