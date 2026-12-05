package com.coolxer.service.workorder;

import com.coolxer.commons.enums.WorkOrderEnums;
import com.coolxer.dao.mysql.entity.WorkOrderTemplate;
import com.coolxer.dao.mysql.entity.WorkOrderTemplateVersion;
import com.coolxer.dao.mysql.repository.WorkOrderTemplateRepository;
import com.coolxer.dao.mysql.repository.WorkOrderTemplateVersionRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WorkOrderTemplateInitializerTest {

    @Test
    void createsThreePublishedGenericTemplates() {
        WorkOrderTemplateRepository templateRepository = mock(WorkOrderTemplateRepository.class);
        WorkOrderTemplateVersionRepository versionRepository =
                mock(WorkOrderTemplateVersionRepository.class);
        AtomicInteger templateId = new AtomicInteger();
        AtomicInteger versionId = new AtomicInteger(100);
        when(templateRepository.findByCode(anyString())).thenReturn(Optional.empty());
        when(templateRepository.save(any(WorkOrderTemplate.class))).thenAnswer(invocation -> {
            WorkOrderTemplate template = invocation.getArgument(0);
            if (template.getId() == null) {
                template.setId(templateId.incrementAndGet());
            }
            return template;
        });
        when(versionRepository.save(any(WorkOrderTemplateVersion.class))).thenAnswer(invocation -> {
            WorkOrderTemplateVersion version = invocation.getArgument(0);
            if (version.getId() == null) {
                version.setId(versionId.incrementAndGet());
            }
            return version;
        });

        new WorkOrderTemplateInitializer(templateRepository, versionRepository).ensureDefaults();

        ArgumentCaptor<WorkOrderTemplate> templateCaptor =
                ArgumentCaptor.forClass(WorkOrderTemplate.class);
        verify(templateRepository, org.mockito.Mockito.times(6)).save(templateCaptor.capture());
        Map<String, WorkOrderTemplate> templates = templateCaptor.getAllValues().stream()
                .collect(Collectors.toMap(WorkOrderTemplate::getCode, template -> template,
                        (left, right) -> right));
        assertThat(templates.keySet()).containsExactlyInAnyOrder(
                "general-approval",
                "general-process",
                "general-approval-process-review");
        assertThat(templates.values()).allSatisfy(template -> {
            assertThat(template.getStatus()).isEqualTo(WorkOrderEnums.TemplateStatus.ENABLED);
            assertThat(template.getPublishedVersionId()).isNotNull();
            assertThat(template.getDraftVersionId()).isNull();
        });

        ArgumentCaptor<WorkOrderTemplateVersion> versionCaptor =
                ArgumentCaptor.forClass(WorkOrderTemplateVersion.class);
        verify(versionRepository, org.mockito.Mockito.times(3)).save(versionCaptor.capture());
        WorkOrderSchemaService schemaService = new WorkOrderSchemaService();
        assertThat(versionCaptor.getAllValues()).allSatisfy(version -> {
            assertThat(version.getStatus()).isEqualTo(WorkOrderEnums.VersionStatus.PUBLISHED);
            assertThat(version.getVersion()).isEqualTo(1);
            assertThat(version.getPublishedAt()).isNotNull();
            assertThat(version.getSlaHours()).isPositive();
            assertThat(version.getVisibleUserIds()).isEqualTo("[]");
            assertThat(version.getDefaultObserverUserIds()).isEqualTo("[]");
            schemaService.normalizeFormSchema(version.getFormSchema());
            List<Map<String, Object>> nodes = WorkOrderSupport.maps(version.getWorkflowNodes());
            assertThat(nodes).isNotEmpty();
            for (Map<String, Object> node : nodes) {
                assertThat(Set.of("APPROVAL", "PROCESS", "REVIEW"))
                        .contains(String.valueOf(node.get("nodeType")));
                assertThat(String.valueOf(node.get("assigneeType"))).isEqualTo("RUNTIME");
                assertThat((List<?>) node.get("fixedUserIds")).isEmpty();
                Object resultSchema = node.get("resultSchema");
                if (resultSchema != null && !String.valueOf(resultSchema).isBlank()) {
                    schemaService.normalizeResultSchema(String.valueOf(resultSchema));
                }
            }
            assertThat(version.getWorkflowNodes()).contains("\"nodeKey\"")
                    .doesNotContain("node_key");
            List<Map<String, Object>> events = WorkOrderSupport.maps(version.getNotificationEvents());
            assertThat(events).hasSize(WorkOrderEnums.EventType.values().length);
            assertThat(events).allSatisfy(event ->
                    assertThat(event.get("enabled")).isEqualTo(false));
        });
    }

    @Test
    void skipsExistingTemplateCodes() {
        WorkOrderTemplateRepository templateRepository = mock(WorkOrderTemplateRepository.class);
        WorkOrderTemplateVersionRepository versionRepository =
                mock(WorkOrderTemplateVersionRepository.class);
        when(templateRepository.findByCode(anyString()))
                .thenReturn(Optional.of(new WorkOrderTemplate()));

        new WorkOrderTemplateInitializer(templateRepository, versionRepository).ensureDefaults();

        verify(templateRepository, never()).save(any(WorkOrderTemplate.class));
        verify(versionRepository, never()).save(any(WorkOrderTemplateVersion.class));
    }
}
