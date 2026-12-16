package com.bitkulcha.notification_engine.domain.model;

import org.immutables.value.Value;

import java.time.Instant;
import java.util.UUID;

@Value.Immutable
public interface AnnouncementModel {
    UUID getId();
    String getMessage();
    Instant getCreatedAt();
}
