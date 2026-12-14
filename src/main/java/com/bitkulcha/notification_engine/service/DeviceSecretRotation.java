package com.bitkulcha.notification_engine.service;

import com.bitkulcha.notification_engine.repository.entity.DeviceEntity;
import com.bitkulcha.notification_engine.repository.entity.HouseEntity;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

/**
 * Moves the boards of a house to new local network secrets when someone stops being a member, so the secrets their
 * app already loaded stop working once a member's app delivers the new ones.
 */
@Service
public class DeviceSecretRotation {

    static final int SECRET_BYTES = 32;

    private final SecureRandom secureRandom = new SecureRandom();

    /**
     * Gives every secured board in the house a new pending secret, the same for all channels of a board. A board
     * that is still moving to an earlier one keeps it, since the board may already use it, and rotates again once
     * that is confirmed.
     */
    public void rotate(HouseEntity house) {
        Map<UUID, String> boardSecrets = new HashMap<>();
        for (DeviceEntity device : house.getDevices()) {
            if (device.getSecret() == null) continue;
            if (device.getPendingSecret() != null) {
                device.setRotateAgain(true);
                continue;
            }
            device.setPendingSecret(boardSecrets.computeIfAbsent(device.boardKey(), key -> newSecret()));
        }
    }

    public String newSecret() {
        byte[] bytes = new byte[SECRET_BYTES];
        secureRandom.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
