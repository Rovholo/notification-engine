package com.bitkulcha.notification_engine.repository;

import com.bitkulcha.notification_engine.repository.entity.PaymentEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface PaymentRepository extends JpaRepository<PaymentEntity, UUID> {

    List<PaymentEntity> findAllByAccountIdOrderByReceivedOnAscRecordedAtAsc(UUID accountId);
}
