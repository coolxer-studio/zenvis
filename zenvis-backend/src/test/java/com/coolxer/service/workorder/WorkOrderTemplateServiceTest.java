package com.coolxer.service.workorder;

import com.coolxer.commons.enums.WorkOrderEnums;
import com.coolxer.commons.exception.ApiException;
import com.coolxer.dao.mysql.entity.User;
import com.coolxer.dao.mysql.entity.WorkOrderTemplate;
import com.coolxer.dao.mysql.entity.WorkOrderTemplateVersion;
import com.coolxer.dao.mysql.repository.WorkOrderRepository;
import com.coolxer.dao.mysql.repository.WorkOrderTemplateRepository;
import com.coolxer.dao.mysql.repository.WorkOrderTemplateVersionRepository;
import com.coolxer.model.workorder.WorkOrderRequest;
import com.coolxer.model.workorder.WorkOrderViews;
import com.coolxer.service.notification.NotificationLinkRenderer;
import com.coolxer.service.notification.NotificationSourceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WorkOrderTemplateServiceTest {

    private WorkOrderTemplateRepository templateRepository;
    private WorkOrderTemplateVersionRepository versionRepository;
    private WorkOrderRepository workOrderRepository;
    private WorkOrderUserDirectory userDirectory;
    private WorkOrderTemplateService service;

    @BeforeEach
    void setUp() {
        templateRepository = mock(WorkOrderTemplateRepository.class);
        versionRepository = mock(WorkOrderTemplateVersionRepository.class);
        workOrderRepository = mock(WorkOrderRepository.class);
        userDirectory = mock(WorkOrderUserDirectory.class);
        service = new WorkOrderTemplateService(
                templateRepository,
                versionRepository,
                workOrderRepository,
                new WorkOrderSchemaService(),
                userDirectory,
                mock(NotificationSourceService.class),
                new NotificationLinkRenderer("https://zenvis.example.com"));
        when(templateRepository.save(any(WorkOrderTemplate.class))).thenAnswer(invocation -> {
            WorkOrderTemplate template = invocation.getArgument(0);
            if (template.getId() == null) {
                template.setId(1);
            }
            return template;
        });
        when(versionRepository.save(any(WorkOrderTemplateVersion.class))).thenAnswer(invocation -> {
            WorkOrderTemplateVersion version = invocation.getArgument(0);
            if (version.getId() == null) {
                version.setId(11);
            }
            return version;
        });
        when(workOrderRepository.countByTemplateIdAndIsDelete(anyInt(), anyInt())).thenReturn(0L);
    }

    @Test
    void createBuildsFirstDraft() {
        when(templateRepository.findByCode("change-request")).thenReturn(Optional.empty());
        when(versionRepository.findById(11)).thenAnswer(invocation -> {
            WorkOrderTemplateVersion version = new WorkOrderTemplateVersion()
                    .setTemplateId(1)
                    .setVersion(1)
                    .setStatus(WorkOrderEnums.VersionStatus.DRAFT)
                    .setName("变更申请")
                    .setPriorityOptions("[\"CRITICAL\",\"HIGH\",\"MEDIUM\",\"LOW\"]")
                    .setDefaultPriority("MEDIUM")
                    .setSlaHours(0)
                    .setFormSchema("[{\"type\":\"textarea\",\"name\":\"description\"}]")
                    .setWorkflowNodes("[{\"nodeKey\":\"process\",\"nodeName\":\"处理\","
                            + "\"nodeType\":\"PROCESS\",\"assigneeType\":\"RUNTIME\"}]")
                    .setNotificationEvents("[]")
                    .setVisibleUserIds("[]")
                    .setDefaultObserverUserIds("[]");
            version.setId(11);
            return Optional.of(version);
        });

        WorkOrderRequest.Template request = new WorkOrderRequest.Template();
        request.setCode("change-request");
        request.setName("变更申请");
        WorkOrderViews.TemplateSummary summary = service.create(user(2), request);

        assertThat(summary.getStatus()).isEqualTo(WorkOrderEnums.TemplateStatus.ENABLED);
        assertThat(summary.getDraftVersion()).isNotNull();
        assertThat(summary.getDraftVersion().getVersion()).isEqualTo(1);
        assertThat(summary.getPublishedVersion()).isNull();
    }

    @Test
    void createRejectsDuplicateCode() {
        when(templateRepository.findByCode("change-request"))
                .thenReturn(Optional.of(template(9)));
        WorkOrderRequest.Template request = new WorkOrderRequest.Template();
        request.setCode("change-request");
        request.setName("变更申请");

        assertThatThrownBy(() -> service.create(user(2), request))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("已存在");
    }

    @Test
    void createDraftClonesPublishedVersion() {
        WorkOrderTemplate template = new WorkOrderTemplate()
                .setCode("change-request")
                .setName("变更申请")
                .setStatus(WorkOrderEnums.TemplateStatus.ENABLED)
                .setPublishedVersionId(10);
        template.setId(1);
        when(templateRepository.findById(1)).thenReturn(Optional.of(template));
        WorkOrderTemplateVersion published = publishedVersion(10, 1);
        when(versionRepository.findById(10)).thenReturn(Optional.of(published));
        when(versionRepository.findByTemplateIdOrderByVersionDesc(1))
                .thenReturn(List.of(published));
        when(versionRepository.save(any(WorkOrderTemplateVersion.class))).thenAnswer(invocation -> {
            WorkOrderTemplateVersion version = invocation.getArgument(0);
            version.setId(12);
            return version;
        });
        WorkOrderTemplateVersion cloned = new WorkOrderTemplateVersion()
                .setTemplateId(1)
                .setVersion(2)
                .setStatus(WorkOrderEnums.VersionStatus.DRAFT)
                .setName("变更申请")
                .setPriorityOptions("[\"HIGH\"]")
                .setDefaultPriority("HIGH")
                .setSlaHours(0)
                .setFormSchema("[{\"type\":\"input-text\",\"name\":\"subject\"}]")
                .setWorkflowNodes("[]")
                .setNotificationEvents("[]")
                .setVisibleUserIds("[]")
                .setDefaultObserverUserIds("[]");
        cloned.setId(12);
        when(versionRepository.findById(12)).thenReturn(Optional.of(cloned));

        WorkOrderViews.TemplateSummary summary = service.createDraft(1, user(2));

        assertThat(summary.getDraftVersion().getVersion()).isEqualTo(2);
        assertThat(summary.getDraftVersion().getFormSchema())
                .isEqualTo(published.getFormSchema());
        assertThat(template.getDraftVersionId()).isEqualTo(12);
    }

    @Test
    void publishRejectsSecondTemplateForSameCompatSource() {
        WorkOrderTemplate template = new WorkOrderTemplate()
                .setCode("onesoc")
                .setName("OneSOC")
                .setStatus(WorkOrderEnums.TemplateStatus.ENABLED)
                .setDraftVersionId(12);
        template.setId(1);
        when(templateRepository.findById(1)).thenReturn(Optional.of(template));
        WorkOrderTemplateVersion draft = validDraft(12, 1);
        draft.setCompatSource(WorkOrderEnums.CompatSource.ONESOC);
        when(versionRepository.findById(12)).thenReturn(Optional.of(draft));
        when(versionRepository.findByStatusAndCompatSource(
                WorkOrderEnums.VersionStatus.PUBLISHED, WorkOrderEnums.CompatSource.ONESOC))
                .thenReturn(List.of(new WorkOrderTemplateVersion()
                        .setTemplateId(99)
                        .setStatus(WorkOrderEnums.VersionStatus.PUBLISHED)
                        .setCompatSource(WorkOrderEnums.CompatSource.ONESOC)
                        .setVersion(1)));
        WorkOrderTemplate other = new WorkOrderTemplate()
                .setStatus(WorkOrderEnums.TemplateStatus.ENABLED);
        other.setId(99);
        when(templateRepository.findById(99)).thenReturn(Optional.of(other));

        assertThatThrownBy(() -> service.publish(1, user(2)))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("已绑定其他");
    }

    @Test
    void publishAllowsCompatSourceWhenOtherTemplateIsDisabled() {
        WorkOrderTemplate template = new WorkOrderTemplate()
                .setCode("onesoc-new")
                .setName("OneSOC 新模板")
                .setStatus(WorkOrderEnums.TemplateStatus.ENABLED)
                .setDraftVersionId(12);
        template.setId(1);
        when(templateRepository.findById(1)).thenReturn(Optional.of(template));
        WorkOrderTemplateVersion draft = validDraft(12, 1);
        draft.setCompatSource(WorkOrderEnums.CompatSource.ONESOC);
        when(versionRepository.findById(12)).thenReturn(Optional.of(draft));
        when(versionRepository.findByStatusAndCompatSource(
                WorkOrderEnums.VersionStatus.PUBLISHED, WorkOrderEnums.CompatSource.ONESOC))
                .thenReturn(List.of(new WorkOrderTemplateVersion()
                        .setTemplateId(99)
                        .setStatus(WorkOrderEnums.VersionStatus.PUBLISHED)
                        .setCompatSource(WorkOrderEnums.CompatSource.ONESOC)
                        .setVersion(1)));
        WorkOrderTemplate disabled = new WorkOrderTemplate()
                .setStatus(WorkOrderEnums.TemplateStatus.DISABLED);
        disabled.setId(99);
        when(templateRepository.findById(99)).thenReturn(Optional.of(disabled));
        when(versionRepository.findByTemplateIdAndStatus(
                1, WorkOrderEnums.VersionStatus.PUBLISHED)).thenReturn(Optional.empty());

        WorkOrderViews.TemplateSummary summary = service.publish(1, user(2));

        assertThat(summary.getPublishedVersion()).isNotNull();
        assertThat(summary.getCompatSource()).isEqualTo(WorkOrderEnums.CompatSource.ONESOC);
    }

    @Test
    void updateDraftStoresCamelCaseNodeContract() {
        WorkOrderTemplate template = new WorkOrderTemplate()
                .setCode("camel-case")
                .setName("节点契约")
                .setStatus(WorkOrderEnums.TemplateStatus.ENABLED)
                .setDraftVersionId(12);
        template.setId(1);
        when(templateRepository.findById(1)).thenReturn(Optional.of(template));
        WorkOrderTemplateVersion draft = validDraft(12, 1);
        when(versionRepository.findById(12)).thenReturn(Optional.of(draft));

        WorkOrderRequest.Version request = new WorkOrderRequest.Version();
        request.setName("节点契约");
        request.setPriorityOptions(List.of("HIGH", "MEDIUM"));
        request.setDefaultPriority("MEDIUM");
        request.setSlaHours(24);
        request.setFormSchema("[{\"type\":\"input-text\",\"name\":\"subject\"}]");
        WorkOrderRequest.Node node = new WorkOrderRequest.Node();
        node.setNodeKey("approve");
        node.setNodeName("审批");
        node.setNodeType(WorkOrderEnums.NodeType.APPROVAL);
        node.setAssigneeType(WorkOrderEnums.AssigneeType.RUNTIME);
        node.setReturnTarget(WorkOrderEnums.ReturnTarget.SELF);
        node.setAllowReject(true);
        node.setRequireComment(true);
        request.setWorkflowNodes(List.of(node));
        WorkOrderRequest.NotificationEvent event = new WorkOrderRequest.NotificationEvent();
        event.setEventType(WorkOrderEnums.EventType.SUBMITTED);
        event.setEnabled(false);
        request.setNotificationEvents(List.of(event));

        service.updateDraft(1, request, user(2));

        assertThat(draft.getWorkflowNodes()).contains("\"nodeKey\":\"approve\"")
                .doesNotContain("node_key");
        assertThat(draft.getNotificationEvents()).contains("\"eventType\":\"SUBMITTED\"")
                .doesNotContain("event_type");
    }

    @Test
    void publishRejectsInvalidNodeResultSchema() {
        WorkOrderTemplate template = new WorkOrderTemplate()
                .setCode("with-result")
                .setName("结果表单")
                .setStatus(WorkOrderEnums.TemplateStatus.ENABLED)
                .setDraftVersionId(12);
        template.setId(1);
        when(templateRepository.findById(1)).thenReturn(Optional.of(template));
        WorkOrderTemplateVersion draft = validDraft(12, 1);
        draft.setWorkflowNodes("[{\"nodeKey\":\"process\",\"nodeName\":\"处理\","
                + "\"nodeType\":\"PROCESS\",\"assigneeType\":\"FIXED\","
                + "\"fixedUserIds\":[2],\"returnTarget\":\"SELF\","
                + "\"resultSchema\":\"[{\\\"type\\\":\\\"iframe\\\",\\\"name\\\":\\\"bad\\\"}]\"}]");
        when(versionRepository.findById(12)).thenReturn(Optional.of(draft));

        assertThatThrownBy(() -> service.publish(1, user(2)))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("iframe");
    }

    @Test
    void deleteRejectsPublishedTemplate() {
        WorkOrderTemplate template = new WorkOrderTemplate()
                .setPublishedVersionId(10);
        template.setIsDelete(0);
        template.setId(1);
        when(templateRepository.findById(1)).thenReturn(Optional.of(template));

        assertThatThrownBy(() -> service.delete(1))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("不能删除");
    }

    private WorkOrderTemplateVersion publishedVersion(int id, int templateId) {
        return validDraft(id, templateId)
                .setStatus(WorkOrderEnums.VersionStatus.PUBLISHED);
    }

    private WorkOrderTemplateVersion validDraft(int id, int templateId) {
        WorkOrderTemplateVersion version = new WorkOrderTemplateVersion()
                .setTemplateId(templateId)
                .setVersion(1)
                .setStatus(WorkOrderEnums.VersionStatus.DRAFT)
                .setName("模板")
                .setPriorityOptions("[\"HIGH\",\"MEDIUM\"]")
                .setDefaultPriority("HIGH")
                .setSlaHours(0)
                .setFormSchema("[{\"type\":\"input-text\",\"name\":\"subject\"}]")
                .setWorkflowNodes("[{\"nodeKey\":\"approve\",\"nodeName\":\"审批\","
                        + "\"nodeType\":\"APPROVAL\",\"assigneeType\":\"FIXED\","
                        + "\"fixedUserIds\":[2],\"returnTarget\":\"SELF\"}]")
                .setNotificationEvents("[]")
                .setVisibleUserIds("[]")
                .setDefaultObserverUserIds("[]");
        version.setId(id);
        return version;
    }

    private WorkOrderTemplate template(int id) {
        WorkOrderTemplate template = new WorkOrderTemplate()
                .setCode("duplicate")
                .setName("重复模板");
        template.setId(id);
        return template;
    }

    private User user(int id) {
        User user = new User();
        user.setId(id);
        return user;
    }
}
