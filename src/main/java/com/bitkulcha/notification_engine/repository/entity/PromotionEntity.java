package com.bitkulcha.notification_engine.repository.entity;

import com.bitkulcha.notification_engine.domain.enums.PromotionKindEnum;
import com.github.f4b6a3.uuid.UuidCreator;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "promotions")
public class PromotionEntity extends AuditedEntity {

    @Id
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "id", length = 36, nullable = false, updatable = false)
    private UUID id = UuidCreator.getTimeOrderedEpoch();

    @Column(nullable = false, length = 100)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PromotionKindEnum kind;

    @Column
    private Integer percent;

    @Column(name = "amount_cents")
    private Long amountCents;

    @Column(nullable = false)
    private boolean active = true;

    /** What this promotion takes off an invoice of this amount, before capping at what is still due. */
    public long discountOn(long amount) {
        return kind == PromotionKindEnum.PERCENT ? Math.round(amount * percent / 100.0) : amountCents;
    }
}
