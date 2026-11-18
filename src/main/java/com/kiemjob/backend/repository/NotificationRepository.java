package com.kiemjob.backend.repository;

import com.kiemjob.backend.entity.Notification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Optional;

@Repository
public interface NotificationRepository extends JpaRepository<Notification, Long> {

    Page<Notification> findByAccountIdOrderByCreatedAtDesc(Long accountId, Pageable pageable);

    long countByAccountIdAndIsReadFalse(Long accountId);

    Optional<Notification> findByIdAndAccountId(Long id, Long accountId);

    @Modifying
    @Query("UPDATE Notification n SET n.isRead = true, n.readAt = :now WHERE n.accountId = :accountId AND n.isRead = false")
    int markAllAsRead(@Param("accountId") Long accountId, @Param("now") LocalDateTime now);
}
