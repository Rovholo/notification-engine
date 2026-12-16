package com.bitkulcha.notification_engine.domain.model;

import com.bitkulcha.notification_engine.domain.enums.PromotionKindEnum;
import org.immutables.value.Value;

import java.util.Optional;
import java.util.UUID;

@Value.Immutable
public interface PromotionModel {
    UUID getId();
    String getName();
    PromotionKindEnum getKind();
    Optional<Integer> getPercent();
    Optional<Long> getAmountCents();
    boolean isActive();
}
