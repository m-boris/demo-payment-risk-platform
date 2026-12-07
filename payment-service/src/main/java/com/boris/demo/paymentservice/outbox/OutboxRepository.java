package com.boris.demo.paymentservice.outbox;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface OutboxRepository extends JpaRepository<OutboxMessageEntity, UUID> {

    /** Locks the oldest unpublished messages; other instances skip them instead of waiting. */
    @Query(value = """
            select * from outbox_message
            where published_at is null
            order by created_at
            limit :limit
            for update skip locked""", nativeQuery = true)
    List<OutboxMessageEntity> lockUnpublished(@Param("limit") int limit);
}
