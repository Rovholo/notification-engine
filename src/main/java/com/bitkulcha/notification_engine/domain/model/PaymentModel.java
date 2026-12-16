package com.bitkulcha.notification_engine.domain.model;

import com.bitkulcha.notification_engine.domain.enums.PaymentSourceEnum;
import org.immutables.value.Value;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

@Value.Immutable
public interface PaymentModel {
    UUID getId();
    UUID getAccountId();
    long getAmountCents();
    LocalDate getReceivedOn();
    PaymentSourceEnum getSource();
    Optional<String> getReference();
    Optional<String> getNote();
    Optional<UUID> getRecordedBy();
    Instant getRecordedAt();
}
