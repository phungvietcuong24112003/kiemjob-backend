package com.kiemjob.backend.repository;

import com.kiemjob.backend.entity.JobPostingOrder;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface JobPostingOrderRepository extends JpaRepository<JobPostingOrder, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM JobPostingOrder o WHERE o.id = :id")
    Optional<JobPostingOrder> findByIdWithLock(@Param("id") Long id);

    Optional<JobPostingOrder> findFirstByJobPost_IdAndStatus(Long jobPostId, String status);

    Optional<JobPostingOrder> findFirstByJobPost_IdOrderByCreatedAtDesc(Long jobPostId);

    Optional<JobPostingOrder> findByVnpTxnRef(String vnpTxnRef);

    boolean existsByVnpTransactionNoAndIdNot(String vnpTransactionNo, Long id);

    boolean existsByJobPost_Id(Long jobPostId);

    boolean existsByJobPost_IdAndStatus(Long jobPostId, String status);

    List<JobPostingOrder> findByStatusAndPaymentDeadlineBeforeAndReconciliationStatusAndVnpTransactionNoIsNull(
            String status,
            LocalDateTime deadline,
            String reconciliationStatus
    );

    Page<JobPostingOrder> findByCompany_IdOrderByCreatedAtDesc(Long companyId, Pageable pageable);

    Page<JobPostingOrder> findByReconciliationStatusNotOrderByCreatedAtDesc(String reconciliationStatus, Pageable pageable);
}
