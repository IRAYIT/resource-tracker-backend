package com.ikonicit.resource.tracker.repository;

import com.ikonicit.resource.tracker.entity.ActivityLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Repository
public interface ActivityLogRepository extends JpaRepository<ActivityLog, Long>,
        JpaSpecificationExecutor<ActivityLog> {

    @Query("SELECT COUNT(a) FROM ActivityLog a WHERE a.createdAt > :since " +
            "AND (a.actorId IS NULL OR a.actorId <> :me)")
    long countUnread(@Param("since") LocalDateTime since, @Param("me") Integer me);

    long countByCreatedAtGreaterThanEqual(LocalDateTime since);

    long countByActionAndCreatedAtGreaterThanEqual(String action, LocalDateTime since);

    @Query("SELECT COUNT(DISTINCT a.actorId) FROM ActivityLog a " +
            "WHERE a.createdAt >= :since AND a.actorId IS NOT NULL")
    long countDistinctActors(@Param("since") LocalDateTime since);

    @Modifying
    @Transactional
    @Query("DELETE FROM ActivityLog a WHERE a.createdAt < :before")
    int deleteOlderThan(@Param("before") LocalDateTime before);
}