package com.coolxer.dao.mysql.repository;

import com.coolxer.dao.mysql.entity.WorkOrder;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;

public interface WorkOrderRepository
        extends BaseRepository<WorkOrder, Integer>, JpaSpecificationExecutor<WorkOrder> {

    Optional<WorkOrder> findByCode(String code);

    long countByTemplateIdAndIsDelete(Integer templateId, Integer isDelete);
}
