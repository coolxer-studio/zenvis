package com.coolxer.controller.system;

import com.coolxer.commons.enums.NotificationChannelType;
import com.coolxer.commons.enums.NotificationSeverity;
import com.coolxer.commons.enums.ResultCodeEnum;
import com.coolxer.commons.exception.ApiException;
import com.coolxer.controller.BaseController;
import com.coolxer.model.base.vo.PageRowsVo;
import com.coolxer.model.base.vo.ResponseWrap;
import com.coolxer.model.system.dto.NotificationMessageSearchDto;
import com.coolxer.model.system.dto.NotificationSendDto;
import com.coolxer.model.system.dto.NotificationSourceDto;
import com.coolxer.model.system.dto.NotificationSourceSearchDto;
import com.coolxer.model.system.dto.NotificationTestSendDto;
import com.coolxer.model.system.vo.NotificationChannelTypeOptionVo;
import com.coolxer.model.system.vo.NotificationMessageVo;
import com.coolxer.model.system.vo.NotificationOptionsVo;
import com.coolxer.model.system.vo.NotificationSourceOptionVo;
import com.coolxer.model.system.vo.NotificationSourceVo;
import com.coolxer.service.notification.NotificationAccessService;
import com.coolxer.service.notification.NotificationService;
import com.coolxer.service.notification.NotificationSourceService;
import com.coolxer.utils.JacksonUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 通知管理。
 */
@Tag(name = "通知管理")
@RestController
@RequestMapping("/api/v1/system/notification")
public class NotificationController extends BaseController {

    private final NotificationSourceService sourceService;
    private final NotificationService notificationService;
    private final NotificationAccessService accessService;

    public NotificationController(NotificationSourceService sourceService,
                                  NotificationService notificationService,
                                  NotificationAccessService accessService) {
        this.sourceService = sourceService;
        this.notificationService = notificationService;
        this.accessService = accessService;
    }

    @GetMapping("/source/list")
    @Operation(summary = "分页查询通知源")
    public ResponseWrap<PageRowsVo<NotificationSourceVo>> sourceList(NotificationSourceSearchDto search) {
        try {
            requireAccess();
            return ResponseWrap.success(sourceService.getPageList(search));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @GetMapping("/source/options")
    @Operation(summary = "查询已启用通知源选项")
    public ResponseWrap<NotificationOptionsVo<NotificationSourceOptionVo>> sourceOptions() {
        try {
            requireAccess();
            return ResponseWrap.success(new NotificationOptionsVo<>(sourceService.options()));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @GetMapping("/source/type/list")
    @Operation(summary = "查询通知渠道类型")
    public ResponseWrap<NotificationOptionsVo<NotificationChannelTypeOptionVo>> sourceTypeList() {
        try {
            requireAccess();
            List<NotificationChannelTypeOptionVo> options = Arrays.stream(NotificationChannelType.values())
                    .map(NotificationChannelTypeOptionVo::from)
                    .toList();
            return ResponseWrap.success(new NotificationOptionsVo<>(options));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @GetMapping("/source/{id}/view")
    @Operation(summary = "查询通知源详情")
    public ResponseWrap<NotificationSourceVo> sourceView(@PathVariable("id") Integer id) {
        try {
            requireAccess();
            return ResponseWrap.success(sourceService.info(id));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @PostMapping("/source/add")
    @Operation(summary = "创建通知源")
    public ResponseWrap<NotificationSourceVo> sourceAdd(@Valid @RequestBody NotificationSourceDto dto) {
        try {
            requireAccess();
            return ResponseWrap.success(sourceService.toVo(sourceService.create(dto)));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @PostMapping("/source/{id}/update")
    @Operation(summary = "更新通知源")
    public ResponseWrap<String> sourceUpdate(@PathVariable("id") Integer id,
                                             @Valid @RequestBody NotificationSourceDto dto) {
        try {
            requireAccess();
            sourceService.update(id, dto);
            return ResponseWrap.success("修改成功");
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @DeleteMapping("/source/{id}")
    @Operation(summary = "删除通知源")
    public ResponseWrap<String> sourceDelete(@PathVariable("id") Integer id) {
        try {
            requireAccess();
            sourceService.delete(id);
            return ResponseWrap.success("删除成功");
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @PostMapping("/source/{id}/test")
    @Operation(summary = "同步测试发送通知")
    public ResponseWrap<NotificationMessageVo> sourceTest(@PathVariable("id") Integer id,
                                                          @RequestBody(required = false) NotificationTestSendDto dto) {
        try {
            requireAccess();
            return ResponseWrap.success(notificationService.test(id, dto));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @GetMapping("/message/list")
    @Operation(summary = "分页查询通知消息")
    public ResponseWrap<PageRowsVo<NotificationMessageVo>> messageList(NotificationMessageSearchDto search) {
        try {
            requireAccess();
            return ResponseWrap.success(notificationService.getPageList(search));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @GetMapping("/message/{id}/view")
    @Operation(summary = "查询通知消息详情")
    public ResponseWrap<NotificationMessageVo> messageView(@PathVariable("id") Integer id) {
        try {
            requireAccess();
            return ResponseWrap.success(notificationService.info(id));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @PostMapping("/message/send")
    @Operation(summary = "异步发送通知")
    public ResponseWrap<NotificationMessageVo> messageSend(@Valid @RequestBody NotificationSendDto dto) {
        try {
            requireAccess();
            return ResponseWrap.success(notificationService.send(dto));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @GetMapping("/message/send")
    @Operation(summary = "通过通知链接模板触发异步发送")
    public ResponseWrap<NotificationMessageVo> messageSendByTemplate(
            @RequestParam("source_id") Integer sourceId,
            @RequestParam("title") String title,
            @RequestParam("content") String content,
            @RequestParam(value = "severity", required = false) String severity,
            @RequestParam(value = "variables", required = false) String variables,
            @RequestParam(value = "link", required = false) String link,
            @RequestParam(value = "link_template", required = false) String linkTemplate) {
        try {
            requireAccess();
            NotificationSendDto dto = new NotificationSendDto();
            dto.setSourceId(sourceId);
            dto.setTitle(title);
            dto.setContent(content);
            dto.setSeverity(parseSeverity(severity));
            dto.setVariables(parseVariables(variables));
            dto.setLink(link);
            dto.setLinkTemplate(linkTemplate);
            return ResponseWrap.success(notificationService.send(dto));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @PostMapping("/message/{id}/retry")
    @Operation(summary = "重发失败通知")
    public ResponseWrap<NotificationMessageVo> messageRetry(@PathVariable("id") Integer id) {
        try {
            requireAccess();
            return ResponseWrap.success(notificationService.retry(id));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    private void requireAccess() {
        accessService.requireManage(getSessionUser());
    }

    private NotificationSeverity parseSeverity(String severity) {
        if (severity == null || severity.isBlank()) {
            return NotificationSeverity.INFO;
        }
        try {
            return NotificationSeverity.valueOf(severity.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                    "通知严重级别不正确，可选 INFO、WARNING、ERROR");
        }
    }

    private Map<String, String> parseVariables(String variables) {
        if (variables == null || variables.isBlank()) {
            return Map.of();
        }
        try {
            Map<?, ?> raw = JacksonUtil.toObject(variables, Map.class);
            if (raw == null || raw.isEmpty()) {
                return Map.of();
            }
            Map<String, String> result = new LinkedHashMap<>();
            raw.forEach((key, value) ->
                    result.put(String.valueOf(key), value == null ? "" : String.valueOf(value)));
            return result;
        } catch (Exception e) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                    "variables 必须是 JSON 对象");
        }
    }
}
