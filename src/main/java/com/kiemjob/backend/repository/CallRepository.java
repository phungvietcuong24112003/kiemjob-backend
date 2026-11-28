package com.kiemjob.backend.repository;

import com.kiemjob.backend.entity.Call;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface CallRepository extends JpaRepository<Call, Long> {

    Optional<Call> findByRoomName(String roomName);

    @Query("SELECT c FROM Call c WHERE (c.callerId = :accountId OR c.receiverId = :accountId) AND c.status = 'ACCEPTED' ORDER BY c.id DESC")
    List<Call> findActiveAcceptedCallsByAccountId(@Param("accountId") Long accountId);

    @Query("SELECT COUNT(c) > 0 FROM Call c WHERE (c.callerId = :accountId OR c.receiverId = :accountId) AND c.status IN ('RINGING', 'ACCEPTED')")
    boolean isAccountInActiveCall(@Param("accountId") Long accountId);

    @Query("SELECT c FROM Call c WHERE c.status = 'RINGING' AND c.createdAt <= :threshold")
    List<Call> findTimedOutRingingCalls(@Param("threshold") LocalDateTime threshold);
}
