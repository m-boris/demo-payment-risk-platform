package com.boris.demo.paymentservice.repository;

import com.boris.demo.paymentservice.entity.OutboxMessageEntity;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface OutboxRepository extends JpaRepository<OutboxMessageEntity, UUID> {

    List<OutboxMessageEntity> findByPublishedAtIsNullOrderByCreatedAt(Limit limit);

    @Transactional
    @Modifying
    @Query("update OutboxMessageEntity m set m.publishedAt = :publishedAt where m.id = :id")
    void markPublished(@Param("id") UUID id, @Param("publishedAt") Instant publishedAt);

    @Transactional
    @Modifying
    @Query("delete from OutboxMessageEntity m where m.publishedAt < :before")
    int deletePublishedBefore(@Param("before") Instant before);
}
