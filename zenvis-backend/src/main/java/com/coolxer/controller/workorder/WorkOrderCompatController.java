package com.coolxer.controller.workorder;

import com.coolxer.aop.AuthorityInterceptor;
import com.coolxer.commons.enums.ResultCodeEnum;
import com.coolxer.commons.enums.WorkOrderEnums;
import com.coolxer.commons.exception.ApiException;
import com.coolxer.controller.BaseController;
import com.coolxer.dao.mysql.entity.User;
import com.coolxer.model.base.vo.ResponseWrap;
import com.coolxer.model.workorder.WorkOrderRequest;
import com.coolxer.model.workorder.WorkOrderViews;
import com.coolxer.service.workorder.WorkOrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * OneSOC/BTW 工单兼容入口。
 */
@Tag(name = "工单兼容接口")
@RestController
@RequestMapping("/api/v1/work-order/compat")
public class WorkOrderCompatController extends BaseController {

    private final WorkOrderService workOrderService;

    public WorkOrderCompatController(WorkOrderService workOrderService) {
        this.workOrderService = workOrderService;
    }

    @PostMapping("/onesoc/work-orders")
    @Operation(summary = "OneSOC 兼容创建工单")
    public ResponseWrap<WorkOrderViews.CompatResult> createOneSoc(
            @Valid @RequestBody WorkOrderRequest.CompatOneSoc request) {
        try {
            requireApplicantIdentity(request.getApplicantUserId());
            return ResponseWrap.success(workOrderService.compatResult(
                    workOrderService.createOneSoc(request),
                    WorkOrderEnums.CompatSource.ONESOC));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    @PostMapping("/btw/tickets")
    @Operation(summary = "BTW 兼容提交工单")
    public ResponseWrap<WorkOrderViews.CompatResult> createBtw(
            @Valid @RequestBody WorkOrderRequest.CompatBtw request) {
        try {
            requireApplicantIdentity(request.getApplicantUserId());
            return ResponseWrap.success(workOrderService.compatResult(
                    workOrderService.createBtw(request),
                    WorkOrderEnums.CompatSource.BTW));
        } catch (Exception e) {
            return ResponseWrap.fail(e);
        }
    }

    private void requireApplicantIdentity(Integer applicantUserId) {
        if (request.getAttribute(AuthorityInterceptor.API_BEARER_USER_ID_ATTR) != null) {
            return;
        }
        User sessionUser = getSessionUser();
        if (sessionUser == null) {
            throw new ApiException(ResultCodeEnum.PLEASE_LOGIN);
        }
        if (!sessionUser.getId().equals(applicantUserId)) {
            throw new ApiException(ResultCodeEnum.NO_AUTHORITY);
        }
    }
}
