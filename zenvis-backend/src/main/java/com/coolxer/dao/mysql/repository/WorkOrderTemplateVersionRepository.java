package com.coolxer.dao.mysql.repository;

import com.coolxer.commons.enums.WorkOrderEnums;
import com.coolxer.dao.mysql.entity.WorkOrderTemplateVersion;

import java.util.List;
import java.util.Optional;

public interface WorkOrderTemplateVersionRepository
        extends BaseRepository<WorkOrderTemplateVersion, Integer> {

    List<WorkOrderTemplateVersion> findByTemplateIdOrderByVersionDesc(Integer templateId);

    Optional<WorkOrderTemplateVersion> findFirstByTemplateIdAndStatus(
            Integer templateId, WorkOrderEnums.VersionStatus status);

    Optional<WorkOrderTemplateVersion> findByTemplateIdAndStatus(
            Integer templateId, WorkOrderEnums.VersionStatus status);

    List<WorkOrderTemplateVersion> findByStatusAndCompatSource(
            WorkOrderEnums.VersionStatus status, WorkOrderEnums.CompatSource compatSource);
}
