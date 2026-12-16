package com.bitkulcha.notification_engine.domain.model;

import com.bitkulcha.notification_engine.domain.enums.AdjustmentKindEnum;
import org.immutables.value.Value;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

@Value.Immutable
public interface AdjustmentModel {
    UUID getId();
    UUID getInvoiceId();
    String getInvoiceNumber();
    AdjustmentKindEnum getKind();
    String getDescription();
    long getAmountCents();
    LocalDate getAppliedOn();
    Optional<UUID> getCreatedBy();
}
