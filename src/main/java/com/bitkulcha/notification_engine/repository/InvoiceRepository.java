package com.bitkulcha.notification_engine.repository;

import com.bitkulcha.notification_engine.repository.entity.InvoiceEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface InvoiceRepository extends JpaRepository<InvoiceEntity, UUID> {

    List<InvoiceEntity> findAllByAccountIdOrderByIssuedOnAscNumberAsc(UUID accountId);

    boolean existsByAccountIdAndPeriod(UUID accountId, String period);

    @Query(value = "SELECT nextval('invoice_number_seq')", nativeQuery = true)
    long nextInvoiceNumber();
}
