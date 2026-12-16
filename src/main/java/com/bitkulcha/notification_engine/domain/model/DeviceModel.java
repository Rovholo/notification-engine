package com.bitkulcha.notification_engine.domain.model;

import com.bitkulcha.notification_engine.domain.enums.DeviceConnectionEnum;
import com.bitkulcha.notification_engine.domain.enums.DeviceSetupStatusEnum;
import com.bitkulcha.notification_engine.domain.enums.DeviceTypeEnum;
import org.immutables.value.Value;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Value.Immutable
public interface DeviceModel {
    UUID getId();
    String getName();
    DeviceTypeEnum getType();
    Optional<String> getStatus();
    DeviceSetupStatusEnum getSetupStatus();
    Optional<String> getSecret();
    Optional<String> getPendingSecret();
    Optional<UUID> getHardwareId();
    Optional<Integer> getChannel();
    Optional<String> getBoardId();
    Optional<Boolean> getNotifyStatus();
    Optional<Boolean> getNotifyConnection();
    Optional<DeviceConnectionEnum> getConnection();
    Optional<Instant> getLastSeenAt();
    /** Who changed it last: empty when the service did, or before this was recorded. */
    Optional<UUID> getUpdatedBy();
    Optional<Instant> getUpdatedAt();

    @Value.Default
    default boolean isBrokerChangePending() {
        return false;
    }

    @Value.Default
    default boolean isHomeAssistantChangePending() {
        return false;
    }

    default boolean notifiesStatus() {
        return getNotifyStatus().orElse(getType().notifiesByDefault());
    }

    default boolean notifiesConnection() {
        return getNotifyConnection().orElse(getType().notifiesByDefault());
    }
}
