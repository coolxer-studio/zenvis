package com.coolxer.plugin.denoise.controller;

import com.coolxer.plugin.denoise.api.PageData;
import com.coolxer.plugin.denoise.api.ResponseWrap;
import com.coolxer.plugin.denoise.model.ApiModels.EventDetail;
import com.coolxer.plugin.denoise.model.ApiModels.RawEventView;
import com.coolxer.plugin.denoise.service.QueryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/events")
public class EventQueryController {

    private final QueryService queryService;

    public EventQueryController(QueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping
    public ResponseWrap<PageData<RawEventView>> list(
            @RequestParam(value = "from", required = false) String from,
            @RequestParam(value = "to", required = false) String to,
            @RequestParam(value = "source_id", required = false) String sourceId,
            @RequestParam(value = "severity", required = false) String severity,
            @RequestParam(value = "handling_status", required = false) String handlingStatus,
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "perPage", defaultValue = "20") int perPage) {
        return ResponseWrap.success(queryService.events(from, to, sourceId, severity,
                handlingStatus, keyword, page, perPage));
    }

    @GetMapping("/{event_uid}")
    public ResponseWrap<EventDetail> detail(@PathVariable("event_uid") String eventUid) {
        return ResponseWrap.success(queryService.event(eventUid));
    }
}
