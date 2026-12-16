package com.bitkulcha.notification_engine.repository;

import com.bitkulcha.notification_engine.domain.enums.InvoiceStatusEnum;
import com.bitkulcha.notification_engine.repository.entity.InvoiceAdjustmentEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface InvoiceAdjustmentRepository extends JpaRepository<InvoiceAdjustmentEntity, UUID> {

    List<InvoiceAdjustmentEntity> findAllByInvoiceIdOrderByCreatedAtAsc(UUID invoiceId);

    List<InvoiceAdjustmentEntity> findAllByInvoiceAccountIdOrderByAppliedOnAscCreatedAtAsc(UUID accountId);

    /** What each given promotion has taken off so far, as [account promotion id, cents], leaving out voided invoices. */
    @Query("SELECT a.accountPromotion.id, SUM(a.amountCents) FROM InvoiceAdjustmentEntity a "
            + "WHERE a.accountPromotion IS NOT NULL AND a.invoice.status <> :voided GROUP BY a.accountPromotion.id")
    List<Object[]> discountsByAccountPromotion(InvoiceStatusEnum voided);
}
