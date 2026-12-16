package com.bitkulcha.notification_engine.domain.model;

import org.immutables.value.Value;

import java.time.Instant;
import java.util.UUID;

@Value.Immutable
public interface BankImportModel {
    UUID getId();
    String getFileName();
    Instant getUploadedAt();
    /** Money coming in, not counting lines already taken from an earlier upload. */
    int getCredits();
    int getMatched();
    int getUnmatched();
    /** Lines skipped because an earlier upload already had them. */
    int getDuplicates();
}
