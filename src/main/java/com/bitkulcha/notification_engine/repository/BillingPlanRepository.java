package com.bitkulcha.notification_engine.repository;

import com.bitkulcha.notification_engine.repository.entity.BillingPlanEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface BillingPlanRepository extends JpaRepository<BillingPlanEntity, UUID> {

    boolean existsByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCaseAndIdNot(String name, UUID id);
}
