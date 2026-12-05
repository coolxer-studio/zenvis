package com.coolxer.dao.mysql.repository;

import com.coolxer.dao.mysql.entity.WorkOrderTemplate;

import java.util.List;
import java.util.Optional;

public interface WorkOrderTemplateRepository extends BaseRepository<WorkOrderTemplate, Integer> {

    Optional<WorkOrderTemplate> findByCode(String code);

    List<WorkOrderTemplate> findByIsDeleteOrderByUpdateTimeDesc(Integer isDelete);
}
