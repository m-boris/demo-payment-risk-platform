package com.boris.demo.paymentservice.repository;

import com.boris.demo.paymentservice.entity.PaymentApprovalEntity;
import com.boris.demo.paymentservice.enums.ApprovalStatusEnum;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Every update checks the version the caller read and increments it. It returns 1 if the caller
 * won, or 0 if someone else changed the row first.
 */
public interface PaymentApprovalRepository extends JpaRepository<PaymentApprovalEntity, UUID> {

    /** Rows that are due to be sent, for the first time or again. */
    @Query("""
            select a from PaymentApprovalEntity a
            where a.status in :statuses
              and a.nextAttemptAt <= :now
              and a.retryCount < :maxAttempts
            order by a.nextAttemptAt
            """)
    List<PaymentApprovalEntity> findSendCandidates(@Param("statuses") Collection<ApprovalStatusEnum> statuses,
                                                   @Param("now") Instant now,
                                                   @Param("maxAttempts") int maxAttempts,
                                                   Limit limit);

    /** Rows that have used all their sends and waited long enough after the last one. */
    @Query("""
            select a from PaymentApprovalEntity a
            where a.status in :statuses
              and a.nextAttemptAt <= :now
              and a.retryCount >= :maxAttempts
            order by a.nextAttemptAt
            """)
    List<PaymentApprovalEntity> findExhausted(@Param("statuses") Collection<ApprovalStatusEnum> statuses,
                                              @Param("now") Instant now,
                                              @Param("maxAttempts") int maxAttempts,
                                              Limit limit);

    /** Takes the row for one send and counts it. Must commit before the message is sent. */
    @Transactional
    @Modifying
    @Query("""
            update PaymentApprovalEntity a
            set a.status        = :sentForApproval,
                a.instanceName  = :instanceName,
                a.sentAt        = :now,
                a.retryCount    = a.retryCount + 1,
                a.nextAttemptAt = :nextAttemptAt,
                a.lastError     = null,
                a.version       = a.version + 1,
                a.updatedAt     = :now
            where a.id = :id and a.version = :version
            """)
    int claim(@Param("id") UUID id, @Param("version") long version,
              @Param("sentForApproval") ApprovalStatusEnum sentForApproval,
              @Param("instanceName") String instanceName,
              @Param("now") Instant now, @Param("nextAttemptAt") Instant nextAttemptAt);

    /** Undoes a claim whose send failed, so that the send isn't counted. */
    @Transactional
    @Modifying
    @Query("""
            update PaymentApprovalEntity a
            set a.status        = :waitingForSending,
                a.retryCount    = a.retryCount - 1,
                a.nextAttemptAt = :nextAttemptAt,
                a.lastError     = :error,
                a.version       = a.version + 1,
                a.updatedAt     = :now
            where a.id = :id and a.version = :claimedVersion
            """)
    int releaseAfterFailure(@Param("id") UUID id, @Param("claimedVersion") long claimedVersion,
                            @Param("waitingForSending") ApprovalStatusEnum waitingForSending,
                            @Param("nextAttemptAt") Instant nextAttemptAt,
                            @Param("error") String error, @Param("now") Instant now);

    /** Gives up on the approval. Runs in the caller's transaction, together with the payment update. */
    @Modifying
    @Query("""
            update PaymentApprovalEntity a
            set a.status    = :approvalFailed,
                a.version   = a.version + 1,
                a.updatedAt = :now
            where a.id = :id and a.version = :version
            """)
    int markFailed(@Param("id") UUID id, @Param("version") long version,
                   @Param("approvalFailed") ApprovalStatusEnum approvalFailed, @Param("now") Instant now);
}
