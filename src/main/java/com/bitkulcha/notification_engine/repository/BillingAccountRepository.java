package com.bitkulcha.notification_engine.repository;

import com.bitkulcha.notification_engine.domain.enums.BillingAccountStatusEnum;
import com.bitkulcha.notification_engine.repository.entity.BillingAccountEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface BillingAccountRepository extends JpaRepository<BillingAccountEntity, UUID> {

    Optional<BillingAccountEntity> findByHouseId(UUID houseId);

    Optional<BillingAccountEntity> findByAccountNumber(String accountNumber);

    List<BillingAccountEntity> findAllByHouseIdIn(Collection<UUID> houseIds);

    boolean existsByHouseId(UUID houseId);

    List<BillingAccountEntity> findAllByStatus(BillingAccountStatusEnum status);

    @Query(value = "SELECT nextval('billing_account_number_seq')", nativeQuery = true)
    long nextAccountNumber();
}
