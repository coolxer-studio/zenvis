package com.coolxer.dao.mysql.repository;

import com.coolxer.commons.enums.NotificationMessageStatus;
import com.coolxer.dao.mysql.entity.NotificationMessage;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.Date;
import java.util.List;

/**
 * 通知消息仓储。
 */
public interface NotificationMessageRepository
        extends JpaRepository<NotificationMessage, Integer>,
        JpaSpecificationExecutor<NotificationMessage> {

    @Query("""
            select m from NotificationMessage m
            where m.status in :statuses
              and m.nextRetryAt is not null
              and m.nextRetryAt <= :now
            order by m.nextRetryAt asc, m.id asc
            """)
    List<NotificationMessage> findNextRunnable(@Param("statuses") Collection<NotificationMessageStatus> statuses,
                                               @Param("now") Date now,
                                               Pageable pageable);

    @Modifying
    @Transactional(transactionManager = "mysqlTransactionManager")
    @Query("""
            update NotificationMessage m
               set m.status = :sending,
                   m.attemptCount = m.attemptCount + 1,
                   m.lastAttemptAt = :now,
                   m.updateTime = :now
             where m.id = :id
               and m.status in :claimable
            """)
    int claim(@Param("id") Integer id,
              @Param("sending") NotificationMessageStatus sending,
              @Param("claimable") Collection<NotificationMessageStatus> claimable,
              @Param("now") Date now);

    @Modifying
    @Transactional(transactionManager = "mysqlTransactionManager")
    @Query("""
            update NotificationMessage m
               set m.status = :retryWait,
                   m.nextRetryAt = :now,
                   m.lastError = :message,
                   m.updateTime = :now
             where m.status = :sending
               and m.lastAttemptAt is not null
               and m.lastAttemptAt < :staleBefore
            """)
    int recoverStaleSending(@Param("sending") NotificationMessageStatus sending,
                            @Param("retryWait") NotificationMessageStatus retryWait,
                            @Param("staleBefore") Date staleBefore,
                            @Param("now") Date now,
                            @Param("message") String message);

    @Modifying
    @Transactional(transactionManager = "mysqlTransactionManager")
    @Query("""
            update NotificationMessage m
               set m.status = :failed,
                   m.lastError = :message,
                   m.nextRetryAt = null,
                   m.finishedAt = :now,
                   m.updateTime = :now
             where m.sourceId = :sourceId
               and m.status in :statuses
            """)
    int failBySource(@Param("sourceId") Integer sourceId,
                     @Param("statuses") Collection<NotificationMessageStatus> statuses,
                     @Param("failed") NotificationMessageStatus failed,
                     @Param("now") Date now,
                     @Param("message") String message);
}
