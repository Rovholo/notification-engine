package com.bitkulcha.notification_engine.domain.enums;

import lombok.Getter;

@Getter
public enum HouseFeatureEnum {
    BLUETOOTH_SETUP(true),
    SHELLY(true);

    private final boolean enabledByDefault;

    HouseFeatureEnum(boolean enabledByDefault) {
        this.enabledByDefault = enabledByDefault;
    }
}
