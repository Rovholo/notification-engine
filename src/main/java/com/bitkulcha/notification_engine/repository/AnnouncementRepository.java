package com.bitkulcha.notification_engine.repository;

import com.bitkulcha.notification_engine.repository.entity.AnnouncementEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface AnnouncementRepository extends JpaRepository<AnnouncementEntity, UUID> {

    Optional<AnnouncementEntity> findFirstByOrderByCreatedAtDesc();
}
