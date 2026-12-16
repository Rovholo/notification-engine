package com.bitkulcha.notification_engine.repository;

import com.bitkulcha.notification_engine.domain.enums.BankLineStatusEnum;
import com.bitkulcha.notification_engine.repository.entity.BankStatementLineEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface BankStatementLineRepository extends JpaRepository<BankStatementLineEntity, UUID> {

    boolean existsByFingerprint(String fingerprint);

    List<BankStatementLineEntity> findAllByStatusOrderByLineDateAsc(BankLineStatusEnum status);

    List<BankStatementLineEntity> findAllByStatementImportIdOrderByLineDateAsc(UUID importId);
}
