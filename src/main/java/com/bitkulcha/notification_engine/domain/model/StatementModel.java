package com.bitkulcha.notification_engine.domain.model;

import org.immutables.value.Value;

import java.time.LocalDate;
import java.util.List;

@Value.Immutable
public interface StatementModel {
    BillingAccountModel getAccount();
    LocalDate getFrom();
    LocalDate getTo();
    long getOpeningBalanceCents();
    List<StatementEntry> getEntries();
    long getClosingBalanceCents();

    @Value.Immutable
    interface StatementEntry {
        LocalDate getDate();
        String getDescription();
        long getDebitCents();
        long getCreditCents();
        long getBalanceCents();
    }
}
