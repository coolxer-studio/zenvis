package com.coolxer.controller.workorder;

import com.coolxer.commons.enums.ResultCodeEnum;
import com.coolxer.commons.exception.ApiException;
import com.coolxer.controller.BaseController;
import com.coolxer.dao.mysql.entity.User;
import com.coolxer.model.base.vo.PageRowsVo;
import com.coolxer.model.base.vo.ResponseWrap;
import com.coolxer.model.system.vo.NotificationOptionsVo;
import com.coolxer.model.system.vo.NotificationSourceOptionVo;
import com.coolxer.model.workorder.WorkOrderRequest;
import com.coolxer.model.workorder.WorkOrderViews;
import com.coolxer.service.workorder.WorkOrderAccessService;
import com.coolxer.service.workorder.WorkOrderService;
import com.coolxer.service.workorder.WorkOrderTemplateService;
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

import java.util.List;
import java.util.Map;

/**
 * 工单模板管理。
 */
@Tag(name = "工单模板")
@RestController
@RequestMapping("/api/v1/work-order/template")
public class WorkOrderTemplateController extends BaseController {

    private final WorkOrderTemplateService templateService;
    private final WorkOrderAccessService accessService;
    private final WorkOrderService workOrderService;

    public WorkOrderTemplateController(WorkOrderTemplateService templateService,
                                       WorkOrderAccessService accessService,
                                       WorkOrderService workOrderService) {
        this.templateService = templateService;
        this.accessService = accessService;
        this.workOrderService = workOrderService;
    }

    @GetMapping("/list")
    @Operation(summary = "分页查询工单模板")
    public ResponseWrap<PageRowsVo<WorkOrderViews.TemplateSummary>> list(
            WorkOrderRequest.TemplateSearch search) {
        try {
            accessService.requireTemplate(requireUser());
            return ResponseWrap.success(templateService.list(search));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @GetMapping("/{id}/view")
    @Operation(summary = "查询工单模板详情")
    public ResponseWrap<WorkOrderViews.TemplateSummary> view(@PathVariable("id") Integer id) {
        try {
            accessService.requireTemplate(requireUser());
            return ResponseWrap.success(templateService.detail(id));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @PostMapping("/add")
    @Operation(summary = "新增工单模板")
    public ResponseWrap<WorkOrderViews.TemplateSummary> add(
            @Valid @RequestBody WorkOrderRequest.Template request) {
        try {
            User user = requireUser();
            accessService.requireTemplate(user);
            return ResponseWrap.success(templateService.create(user, request));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @PostMapping("/{id}/draft")
    @Operation(summary = "获取或创建模板草稿")
    public ResponseWrap<WorkOrderViews.TemplateSummary> draft(@PathVariable("id") Integer id) {
        try {
            User user = requireUser();
            accessService.requireTemplate(user);
            return ResponseWrap.success(templateService.createDraft(id, user));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @PostMapping("/{id}/update-draft")
    @Operation(summary = "更新模板草稿")
    public ResponseWrap<WorkOrderViews.TemplateSummary> updateDraft(
            @PathVariable("id") Integer id,
            @Valid @RequestBody WorkOrderRequest.Version request) {
        try {
            User user = requireUser();
            accessService.requireTemplate(user);
            return ResponseWrap.success(templateService.updateDraft(id, request, user));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @PostMapping("/{id}/publish")
    @Operation(summary = "发布模板草稿")
    public ResponseWrap<WorkOrderViews.TemplateSummary> publish(@PathVariable("id") Integer id) {
        try {
            User user = requireUser();
            accessService.requireTemplate(user);
            return ResponseWrap.success(templateService.publish(id, user));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @PostMapping("/{id}/disable")
    @Operation(summary = "停用模板")
    public ResponseWrap<WorkOrderViews.TemplateSummary> disable(@PathVariable("id") Integer id) {
        try {
            accessService.requireTemplate(requireUser());
            return ResponseWrap.success(templateService.setEnabled(id, false));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @PostMapping("/{id}/enable")
    @Operation(summary = "启用模板")
    public ResponseWrap<WorkOrderViews.TemplateSummary> enable(@PathVariable("id") Integer id) {
        try {
            accessService.requireTemplate(requireUser());
            return ResponseWrap.success(templateService.setEnabled(id, true));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "删除未发布模板")
    public ResponseWrap<Void> delete(@PathVariable("id") Integer id) {
        try {
            accessService.requireTemplate(requireUser());
            templateService.delete(id);
            return ResponseWrap.success();
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @GetMapping("/options")
    @Operation(summary = "查询当前用户可用模板")
    public ResponseWrap<List<WorkOrderViews.TemplateOption>> options() {
        try {
            User user = requireUser();
            accessService.requireUserOptions(user);
            return ResponseWrap.success(templateService.options(user, accessService));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @GetMapping("/notification-source-options")
    @Operation(summary = "查询模板可绑定通知源")
    public ResponseWrap<NotificationOptionsVo<NotificationSourceOptionVo>> notificationSourceOptions() {
        try {
            accessService.requireTemplate(requireUser());
            return ResponseWrap.success(templateService.notificationSourceOptions());
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @GetMapping("/{id}/form-schema")
    @Operation(summary = "查询模板申请表单 Schema")
    public ResponseWrap<Map<String, Object>> formSchema(@PathVariable("id") Integer id) {
        try {
            User user = requireUser();
            accessService.requireUserOptions(user);
            return ResponseWrap.success(workOrderService.listFormSchema(user, id));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @GetMapping("/create-schema")
    @Operation(summary = "查询新建工单弹窗 Schema")
    public ResponseWrap<Map<String, Object>> createSchema(
            @RequestParam(value = "template_id", required = false) String templateId,
            @RequestParam(value = "stage", required = false) String stage,
            @RequestParam(value = "ticket_id", required = false) String ticketId) {
        try {
            return ResponseWrap.success(
                    workOrderService.createDialogSchema(requireUser(), templateId, stage, ticketId));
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
