package com.bitkulcha.notification_engine.domain.model;

import com.bitkulcha.notification_engine.domain.enums.BankLineStatusEnum;
import org.immutables.value.Value;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

@Value.Immutable
public interface BankLineModel {
    UUID getId();
    UUID getImportId();
    LocalDate getDate();
    long getAmountCents();
    String getDescription();
    BankLineStatusEnum getStatus();
    Optional<String> getAccountNumber();
    Optional<UUID> getPaymentId();
}
