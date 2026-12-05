package com.coolxer.controller.system;

import com.coolxer.commons.enums.McpApprovalPolicy;
import com.coolxer.commons.enums.WorkOrderEnums;
import com.coolxer.commons.exception.ApiException;
import com.coolxer.dao.mysql.entity.User;
import com.coolxer.dao.mysql.entity.WorkOrderTemplateVersion;
import com.coolxer.model.base.vo.PageRowsVo;
import com.coolxer.model.workorder.WorkOrderRequest;
import com.coolxer.model.workorder.WorkOrderViews;
import com.coolxer.service.dih.mcp.McpToolApproval;
import com.coolxer.service.workorder.WorkOrderAccessService;
import com.coolxer.service.workorder.WorkOrderService;
import com.coolxer.service.workorder.WorkOrderTemplateService;
import com.coolxer.service.workorder.WorkOrderUserDirectory;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.tool.annotation.Tool;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WorkOrderMcpToolTest {

    @Test
    void exposesCanonicalToolsWithExpectedApprovalPolicies() {
        Map<String, McpToolApproval> tools = Arrays.stream(WorkOrderMcpTool.class.getDeclaredMethods())
                .filter(method -> method.isAnnotationPresent(Tool.class))
                .collect(Collectors.toMap(
                        method -> method.getAnnotation(Tool.class).name(),
                        method -> method.getAnnotation(McpToolApproval.class)));

        assertThat(tools.keySet()).containsExactlyInAnyOrder(
                "work_order_create", "work_order_get",
                "work_order_list", "ticket_submit");
        assertThat(tools.get("work_order_create").value()).isEqualTo(McpApprovalPolicy.ASK);
        assertThat(tools.get("ticket_submit").value()).isEqualTo(McpApprovalPolicy.ASK);
        assertThat(tools.get("work_order_get").value()).isEqualTo(McpApprovalPolicy.ALLOW);
        assertThat(tools.get("work_order_list").value()).isEqualTo(McpApprovalPolicy.ALLOW);
    }

    @Test
    void requiresExplicitSnakeCaseUserParameters() {
        Method create = Arrays.stream(WorkOrderMcpTool.class.getDeclaredMethods())
                .filter(method -> method.getName().equals("create"))
                .findFirst().orElseThrow();
        List<String> createParams = Arrays.stream(create.getParameters())
                .map(java.lang.reflect.Parameter::getName)
                .toList();
        Method get = Arrays.stream(WorkOrderMcpTool.class.getDeclaredMethods())
                .filter(method -> method.getName().equals("get"))
                .findFirst().orElseThrow();
        List<String> getParams = Arrays.stream(get.getParameters())
                .map(java.lang.reflect.Parameter::getName)
                .toList();

        assertThat(createParams).contains("applicant_user_id");
        assertThat(getParams).contains("requester_user_id");
    }

    @Test
    void listDefaultsToInvolvedScopeAndValidatesUser() {
        WorkOrderService workOrderService = mock(WorkOrderService.class);
        WorkOrderUserDirectory userDirectory = mock(WorkOrderUserDirectory.class);
        User user = new User();
        user.setId(1);
        when(userDirectory.require(1)).thenReturn(user);
        when(workOrderService.list(any(), any()))
                .thenReturn(new PageRowsVo<>(List.of(), 0));
        WorkOrderMcpTool tool = new WorkOrderMcpTool(
                workOrderService, mock(WorkOrderTemplateService.class),
                mock(WorkOrderAccessService.class), userDirectory);

        tool.list(1, null, "pending", "关键词", 3, 500);

        ArgumentCaptor<WorkOrderRequest.Search> captor =
                ArgumentCaptor.forClass(WorkOrderRequest.Search.class);
        verify(workOrderService).list(any(), captor.capture());
        assertThat(captor.getValue().getScope()).isEqualTo("INVOLVED");
        assertThat(captor.getValue().getStatus()).isEqualTo(
                com.coolxer.commons.enums.WorkOrderEnums.Status.PENDING);
        assertThat(captor.getValue().getPage()).isEqualTo(3);
        assertThat(captor.getValue().getPerPage()).isEqualTo(100);
    }

    @Test
    void getRequiresValidRequesterAndTicketIdentity() {
        WorkOrderService workOrderService = mock(WorkOrderService.class);
        WorkOrderUserDirectory userDirectory = mock(WorkOrderUserDirectory.class);
        User user = new User();
        user.setId(1);
        when(userDirectory.require(1)).thenReturn(user);
        WorkOrderMcpTool tool = new WorkOrderMcpTool(
                workOrderService, mock(WorkOrderTemplateService.class),
                mock(WorkOrderAccessService.class), userDirectory);

        assertThatThrownBy(() -> tool.get(1, null, null))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("ticket_id");
    }

    @Test
    void createBindsIdempotencyHashToApplicantAndRequestFields() {
        WorkOrderService workOrderService = mock(WorkOrderService.class);
        WorkOrderTemplateService templateService = mock(WorkOrderTemplateService.class);
        WorkOrderAccessService accessService = mock(WorkOrderAccessService.class);
        WorkOrderUserDirectory userDirectory = mock(WorkOrderUserDirectory.class);
        User applicant = new User();
        applicant.setId(7);
        when(userDirectory.require(7)).thenReturn(applicant);
        when(templateService.resolvePublishedTemplateId("change-request")).thenReturn(3);
        WorkOrderTemplateVersion version = new WorkOrderTemplateVersion()
                .setTemplateId(3)
                .setWorkflowNodes("[{\"nodeKey\":\"process\","
                        + "\"nodeType\":\"PROCESS\",\"assigneeType\":\"RUNTIME\"}]");
        when(templateService.requirePublishedForUser(3, applicant, accessService))
                .thenReturn(version);
        WorkOrderViews.ListItem ticket = new WorkOrderViews.ListItem();
        ticket.setId(11);
        ticket.setCode("WO-1");
        ticket.setStatus(WorkOrderEnums.Status.PENDING);
        WorkOrderViews.Detail detail = new WorkOrderViews.Detail();
        detail.setTicket(ticket);
        when(workOrderService.createIdempotent(
                eq(applicant), any(), eq(WorkOrderEnums.Origin.MCP), isNull(),
                eq("MCP"), eq("idem-1"), any(), anyBoolean()))
                .thenReturn(new WorkOrderViews.CreateResult(true, detail));
        WorkOrderMcpTool tool = new WorkOrderMcpTool(
                workOrderService, templateService, accessService, userDirectory);

        tool.create(7, null, "change-request", "标题", "HIGH",
                Map.of("description", "内容"), List.of(2), Map.of(),
                List.of(4), "idem-1", "EXT-1");

        ArgumentCaptor<Object> hashSource = ArgumentCaptor.forClass(Object.class);
        verify(workOrderService).createIdempotent(
                eq(applicant), any(), eq(WorkOrderEnums.Origin.MCP), isNull(),
                eq("MCP"), eq("idem-1"), hashSource.capture(), anyBoolean());
        Map<?, ?> source = (Map<?, ?>) hashSource.getValue();
        assertThat(source.get("applicant_user_id")).isEqualTo(7);
        assertThat(source.get("template_id")).isEqualTo(3);
        assertThat(source.get("title")).isEqualTo("标题");
        assertThat(source.get("observer_user_ids")).isEqualTo(List.of(4));
        assertThat(source.get("external_ref")).isEqualTo("EXT-1");
    }
}
