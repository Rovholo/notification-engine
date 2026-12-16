package com.bitkulcha.notification_engine.domain.model;

import com.bitkulcha.notification_engine.domain.enums.ApprovalStatusEnum;
import org.immutables.value.Value;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Value.Immutable
public interface WaiverModel {
    UUID getId();
    UUID getInvoiceId();
    String getInvoiceNumber();
    String getAccountNumber();
    /** What was asked for; missing for everything the invoice is still for. */
    Optional<Long> getAmountCents();
    /** What was taken off once it was approved. */
    Optional<Long> getAppliedCents();
    String getReason();
    ApprovalStatusEnum getStatus();
    Optional<UUID> getRequestedBy();
    Instant getRequestedAt();
    Optional<UUID> getReviewedBy();
    Optional<Instant> getReviewedAt();
    Optional<String> getReviewNote();
}
