package com.bitkulcha.notification_engine.domain.model;

import org.immutables.value.Value;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Value.Immutable
public interface UserModel {
    UUID getId();
    String getName();
    String getSurname();
    String getEmail();
    Optional<String> getCell();
    Set<Role> getRoles();
    Optional<Instant> getDisabledAt();
    /** Who changed it last: empty when the service did, or before this was recorded. */
    Optional<UUID> getUpdatedBy();
    Optional<Instant> getUpdatedAt();
}
