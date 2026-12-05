package com.coolxer.controller.workorder;

import com.coolxer.commons.enums.ResultCodeEnum;
import com.coolxer.commons.enums.WorkOrderEnums;
import com.coolxer.commons.exception.ApiException;
import com.coolxer.controller.BaseController;
import com.coolxer.dao.mysql.entity.User;
import com.coolxer.model.base.vo.PageRowsVo;
import com.coolxer.model.base.vo.ResponseWrap;
import com.coolxer.model.workorder.WorkOrderRequest;
import com.coolxer.model.workorder.WorkOrderViews;
import com.coolxer.service.workorder.WorkOrderAccessService;
import com.coolxer.service.workorder.WorkOrderAttachmentService;
import com.coolxer.service.workorder.WorkOrderService;
import com.coolxer.service.workorder.WorkOrderUserDirectory;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * 工单申请、办理和查询。
 */
@Tag(name = "工单管理")
@RestController
@RequestMapping("/api/v1/work-order")
public class WorkOrderController extends BaseController {

    private final WorkOrderService workOrderService;
    private final WorkOrderAccessService accessService;
    private final WorkOrderUserDirectory userDirectory;
    private final WorkOrderAttachmentService attachmentService;

    public WorkOrderController(WorkOrderService workOrderService,
                               WorkOrderAccessService accessService,
                               WorkOrderUserDirectory userDirectory,
                               WorkOrderAttachmentService attachmentService) {
        this.workOrderService = workOrderService;
        this.accessService = accessService;
        this.userDirectory = userDirectory;
        this.attachmentService = attachmentService;
    }

    @GetMapping("/list")
    @Operation(summary = "查询工单列表")
    public ResponseWrap<PageRowsVo<WorkOrderViews.ListItem>> list(WorkOrderRequest.Search search) {
        try {
            return ResponseWrap.success(workOrderService.list(requireUser(), search));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @GetMapping("/statistics")
    @Operation(summary = "查询工单统计")
    public ResponseWrap<WorkOrderViews.Statistics> statistics() {
        try {
            return ResponseWrap.success(workOrderService.statistics(requireUser()));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @GetMapping("/options/users")
    @Operation(summary = "查询工单用户选项")
    public ResponseWrap<List<WorkOrderViews.UserOption>> userOptions(
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "limit", required = false) Integer limit) {
        try {
            accessService.requireUserOptions(requireUser());
            return ResponseWrap.success(userDirectory.options(keyword, limit));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @GetMapping("/{id}/view")
    @Operation(summary = "查询工单详情")
    public ResponseWrap<WorkOrderViews.Detail> view(@PathVariable("id") Integer id) {
        try {
            return ResponseWrap.success(workOrderService.detail(requireUser(), id));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @GetMapping("/{id}/timeline")
    @Operation(summary = "查询工单时间线")
    public ResponseWrap<List<WorkOrderViews.ActionView>> timeline(@PathVariable("id") Integer id) {
        try {
            return ResponseWrap.success(workOrderService.timeline(requireUser(), id));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @PostMapping("/add")
    @Operation(summary = "创建工单草稿")
    public ResponseWrap<WorkOrderViews.Detail> add(
            @Valid @RequestBody WorkOrderRequest.Create request) {
        try {
            return ResponseWrap.success(workOrderService.create(requireUser(), request));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @PostMapping("/{id}/update")
    @Operation(summary = "更新工单草稿")
    public ResponseWrap<WorkOrderViews.Detail> update(
            @PathVariable("id") Integer id,
            @Valid @RequestBody WorkOrderRequest.Create request) {
        try {
            return ResponseWrap.success(workOrderService.update(requireUser(), id, request));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @PostMapping("/{id}/submit")
    @Operation(summary = "提交工单")
    public ResponseWrap<WorkOrderViews.Detail> submit(
            @PathVariable("id") Integer id,
            @RequestBody(required = false) WorkOrderRequest.Submit request) {
        try {
            return ResponseWrap.success(workOrderService.submit(requireUser(), id,
                    request == null ? new WorkOrderRequest.Submit() : request));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @PostMapping("/{id}/action")
    @Operation(summary = "办理工单")
    public ResponseWrap<WorkOrderViews.Detail> action(
            @PathVariable("id") Integer id,
            @Valid @RequestBody WorkOrderRequest.Action request) {
        try {
            return ResponseWrap.success(workOrderService.action(requireUser(), id, request));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @PostMapping("/{id}/cancel")
    @Operation(summary = "取消工单")
    public ResponseWrap<WorkOrderViews.Detail> cancel(
            @PathVariable("id") Integer id,
            @Valid @RequestBody WorkOrderRequest.Cancel request) {
        try {
            return ResponseWrap.success(workOrderService.cancel(requireUser(), id, request));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @GetMapping("/{id}/form-schema")
    @Operation(summary = "查询工单表单 Schema")
    public ResponseWrap<Map<String, Object>> formSchema(@PathVariable("id") Integer id) {
        try {
            return ResponseWrap.success(workOrderService.detailFormSchema(requireUser(), id));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @GetMapping("/{id}/submit-form-schema")
    @Operation(summary = "查询工单提交 Schema")
    public ResponseWrap<Map<String, Object>> submitFormSchema(@PathVariable("id") Integer id) {
        try {
            return ResponseWrap.success(workOrderService.submitFormSchema(requireUser(), id));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @GetMapping("/{id}/edit-form-schema")
    @Operation(summary = "查询工单草稿编辑 Schema")
    public ResponseWrap<Map<String, Object>> editFormSchema(@PathVariable("id") Integer id) {
        try {
            return ResponseWrap.success(workOrderService.editFormSchema(requireUser(), id));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @GetMapping("/{id}/action-form-schema")
    @Operation(summary = "查询工单动作 Schema")
    public ResponseWrap<Map<String, Object>> actionFormSchema(
            @PathVariable("id") Integer id,
            @RequestParam("action") WorkOrderEnums.ActionType action) {
        try {
            return ResponseWrap.success(workOrderService.actionFormSchema(requireUser(), id, action));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @PostMapping("/{id}/attachment/upload")
    @Operation(summary = "上传工单附件")
    public ResponseWrap<WorkOrderViews.AttachmentView> uploadAttachment(
            @PathVariable("id") Integer id,
            @RequestParam(value = "action_id", required = false) Integer actionId,
            @RequestParam("file") MultipartFile file) {
        try {
            return ResponseWrap.success(attachmentService.toView(
                    attachmentService.upload(requireUser(), id, actionId, file)));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @PostMapping("/attachment/upload-temp")
    @Operation(summary = "上传创建工单临时附件")
    public ResponseWrap<WorkOrderViews.AttachmentView> uploadTemporaryAttachment(
            @RequestParam("file") MultipartFile file) {
        try {
            return ResponseWrap.success(attachmentService.toView(
                    attachmentService.uploadTemporary(requireUser(), file)));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @GetMapping("/{id}/attachment/{attachmentId}/download")
    public ResponseEntity<Resource> downloadAttachment(@PathVariable("id") Integer id,
                                                       @PathVariable("attachmentId") Integer attachmentId) {
        try {
            WorkOrderAttachmentService.Download download =
                    attachmentService.download(requireUser(), id, attachmentId);
            String encoded = URLEncoder.encode(download.fileName(), StandardCharsets.UTF_8)
                    .replace("+", "%20");
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .contentLength(download.size())
                    .header(HttpHeaders.CONTENT_DISPOSITION,
                            "attachment; filename*=UTF-8''" + encoded)
                    .body(new InputStreamResource(download.stream()));
        } catch (ApiException e) {
            HttpStatus status = e.getCode() == ResultCodeEnum.NO_AUTHORITY.getCode()
                    ? HttpStatus.FORBIDDEN : HttpStatus.NOT_FOUND;
            return ResponseEntity.status(status).build();
        } catch (RuntimeException e) {
            return ResponseEntity.notFound().build();
        }
    }

    @DeleteMapping("/{id}/attachment/{attachmentId}")
    @Operation(summary = "删除工单附件")
    public ResponseWrap<Void> deleteAttachment(@PathVariable("id") Integer id,
                                               @PathVariable("attachmentId") Integer attachmentId) {
        try {
            attachmentService.delete(requireUser(), id, attachmentId);
            return ResponseWrap.success();
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    private User requireUser() {
        User user = getSessionUser();
        if (user == null) {
            throw new ApiException(ResultCodeEnum.PLEASE_LOGIN);
        }
        return user;
    }
}
