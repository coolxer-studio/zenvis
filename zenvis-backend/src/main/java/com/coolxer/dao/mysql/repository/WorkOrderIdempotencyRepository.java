package com.coolxer.dao.mysql.repository;

import com.coolxer.dao.mysql.entity.WorkOrderIdempotency;

import java.util.Optional;

public interface WorkOrderIdempotencyRepository
        extends BaseRepository<WorkOrderIdempotency, Integer> {

    Optional<WorkOrderIdempotency> findByScopeAndIdempotencyKey(
            String scope, String idempotencyKey);
}
