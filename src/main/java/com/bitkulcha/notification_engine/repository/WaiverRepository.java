package com.bitkulcha.notification_engine.repository;

import com.bitkulcha.notification_engine.domain.enums.ApprovalStatusEnum;
import com.bitkulcha.notification_engine.repository.entity.WaiverEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface WaiverRepository extends JpaRepository<WaiverEntity, UUID> {

    List<WaiverEntity> findAllByStatusOrderByRequestedAtAsc(ApprovalStatusEnum status);
}
