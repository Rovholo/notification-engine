package com.bitkulcha.notification_engine.domain.model;

import com.bitkulcha.notification_engine.domain.enums.ApprovalStatusEnum;
import org.immutables.value.Value;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Value.Immutable
public interface AccountPromotionModel {
    UUID getId();
    UUID getAccountId();
    String getAccountNumber();
    String getHouseName();
    PromotionModel getPromotion();
    String getStartsPeriod();
    Optional<String> getEndsPeriod();
    Optional<UUID> getCreatedBy();
    Instant getCreatedAt();
    ApprovalStatusEnum getStatus();
    Optional<UUID> getApprovedBy();
    Optional<Instant> getApprovedAt();
    Optional<String> getReviewNote();
    /** What this promotion has taken off the account's invoices so far, leaving out voided ones. */
    long getDiscountedCents();
}
