package com.bitkulcha.notification_engine.domain.model;

import com.bitkulcha.notification_engine.domain.enums.InvoiceStatusEnum;
import org.immutables.value.Value;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

@Value.Immutable
public interface InvoiceModel {
    UUID getId();
    UUID getAccountId();
    String getAccountNumber();
    String getNumber();
    String getPeriod();
    String getPlanName();
    /** The full price of the plan for the month. */
    long getAmountCents();
    /** What promotions and waivers took off. */
    long getAdjustmentCents();
    long getPaidCents();
    LocalDate getIssuedOn();
    LocalDate getDueOn();
    InvoiceStatusEnum getStatus();
    Optional<Instant> getEmailedAt();
}
