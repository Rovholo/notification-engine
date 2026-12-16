package com.bitkulcha.notification_engine.domain.model;

import com.bitkulcha.notification_engine.domain.enums.MessageChannelEnum;
import com.bitkulcha.notification_engine.domain.enums.MessageTargetEnum;
import org.immutables.value.Value;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Value.Immutable
public interface AdminMessageModel {
    UUID getId();
    MessageChannelEnum getChannel();
    MessageTargetEnum getTarget();
    Optional<UUID> getTargetUserId();
    Optional<UUID> getTargetHouseId();
    String getTitle();
    String getBody();
    /** How many users it was meant for. */
    int getRecipients();
    /** How many of them it couldn't be sent to. */
    int getFailed();
    Optional<UUID> getSentBy();
    Instant getSentAt();
}
