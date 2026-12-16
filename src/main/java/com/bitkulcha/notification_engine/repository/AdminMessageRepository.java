package com.bitkulcha.notification_engine.repository;

import com.bitkulcha.notification_engine.repository.entity.AdminMessageEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface AdminMessageRepository extends JpaRepository<AdminMessageEntity, UUID> {

    List<AdminMessageEntity> findAllByOrderBySentAtDesc();
}
