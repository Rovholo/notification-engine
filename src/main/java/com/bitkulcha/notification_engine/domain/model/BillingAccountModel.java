package com.bitkulcha.notification_engine.domain.model;

import com.bitkulcha.notification_engine.domain.enums.BillingAccountStatusEnum;
import org.immutables.value.Value;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Value.Immutable
public interface BillingAccountModel {
    UUID getId();
    String getAccountNumber();
    UUID getHouseId();
    String getHouseName();
    BillingPlanModel getPlan();
    BillingAccountStatusEnum getStatus();
    Instant getOpenedAt();
    /** Invoiced minus paid. Negative when the account is in credit. */
    long getBalanceCents();
    /** What is still unpaid on invoices past their due date. */
    long getOverdueCents();
    /** Everything promotions and waivers took off the account's invoices. */
    long getAdjustedCents();
    /** Who changed it last: empty when the service did, or before this was recorded. */
    Optional<UUID> getUpdatedBy();
    Optional<Instant> getUpdatedAt();
}
