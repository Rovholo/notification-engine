package com.bitkulcha.notification_engine.domain.model;

import org.immutables.value.Value;

import java.util.UUID;

@Value.Immutable
public interface BillingPlanModel {
    UUID getId();
    String getName();
    long getMonthlyAmountCents();
    boolean isActive();
}
