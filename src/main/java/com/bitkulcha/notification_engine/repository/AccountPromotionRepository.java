package com.bitkulcha.notification_engine.repository;

import com.bitkulcha.notification_engine.repository.entity.AccountPromotionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface AccountPromotionRepository extends JpaRepository<AccountPromotionEntity, UUID> {

    List<AccountPromotionEntity> findAllByAccountIdOrderByCreatedAtAsc(UUID accountId);
}
