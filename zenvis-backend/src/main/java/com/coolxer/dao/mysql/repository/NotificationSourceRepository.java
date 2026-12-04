package com.coolxer.dao.mysql.repository;

import com.coolxer.dao.mysql.entity.NotificationSource;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.Optional;

/**
 * 通知源仓储。
 */
public interface NotificationSourceRepository
        extends JpaRepository<NotificationSource, Integer>,
        JpaSpecificationExecutor<NotificationSource> {

    Optional<NotificationSource> findByName(String name);

    Optional<NotificationSource> findByNameAndIdNot(String name, Integer id);

    List<NotificationSource> findByEnabledTrueOrderByNameAsc();
}
