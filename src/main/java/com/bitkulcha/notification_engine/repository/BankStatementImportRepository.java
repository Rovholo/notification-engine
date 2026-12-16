package com.bitkulcha.notification_engine.repository;

import com.bitkulcha.notification_engine.repository.entity.BankStatementImportEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface BankStatementImportRepository extends JpaRepository<BankStatementImportEntity, UUID> {

    List<BankStatementImportEntity> findAllByOrderByUploadedAtDesc();
}
