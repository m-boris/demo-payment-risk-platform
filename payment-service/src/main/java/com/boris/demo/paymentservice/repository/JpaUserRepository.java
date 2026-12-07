package com.boris.demo.paymentservice.repository;

import com.boris.demo.paymentservice.entity.UserEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;


public interface JpaUserRepository extends JpaRepository<UserEntity, UUID > {
    Page<UserEntity> findByFullNameIgnoreCaseContaining(String query, Pageable pageable);

    List<UserEntity> findByFullName(String fullName);

    Optional<UserEntity> findBySubject(String subject);

    boolean existsBySubject(String subject);
}
