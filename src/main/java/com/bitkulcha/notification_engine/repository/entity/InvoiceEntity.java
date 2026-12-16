package com.bitkulcha.notification_engine.repository.entity;

import com.bitkulcha.notification_engine.domain.enums.InvoiceStatusEnum;
import com.github.f4b6a3.uuid.UuidCreator;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "invoices")
public class InvoiceEntity extends AuditedEntity {

    @Id
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "id", length = 36, nullable = false, updatable = false)
    private UUID id = UuidCreator.getTimeOrderedEpoch();

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "account_id", nullable = false, updatable = false)
    private BillingAccountEntity account;

    @Column(nullable = false, length = 20, updatable = false)
    private String number;

    @Column(nullable = false, length = 7, updatable = false)
    private String period;

    @Column(name = "plan_name", nullable = false, length = 100, updatable = false)
    private String planName;

    @Column(name = "amount_cents", nullable = false, updatable = false)
    private long amountCents;

    @Column(name = "adjustment_cents", nullable = false)
    private long adjustmentCents;

    @Column(name = "paid_cents", nullable = false)
    private long paidCents;

    @Column(name = "issued_on", nullable = false, updatable = false)
    private LocalDate issuedOn;

    @Column(name = "due_on", nullable = false, updatable = false)
    private LocalDate dueOn;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private InvoiceStatusEnum status = InvoiceStatusEnum.OPEN;

    @Column(name = "emailed_at")
    private Instant emailedAt;

    /** The full price less promotions and waivers. */
    public long dueCents() {
        return amountCents - adjustmentCents;
    }

    public long outstandingCents() {
        return status == InvoiceStatusEnum.VOID ? 0 : dueCents() - paidCents;
    }
}
