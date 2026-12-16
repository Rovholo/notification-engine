package com.bitkulcha.notification_engine.service;

import com.bitkulcha.notification_engine.domain.model.HouseModel;
import com.bitkulcha.notification_engine.exception.HouseLimitException;
import com.bitkulcha.notification_engine.repository.entity.DeviceEntity;
import com.bitkulcha.notification_engine.repository.entity.HouseEntity;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * How many boards and residents a house may have: the service's defaults, or what an admin set for that house. A board
 * with several channels counts once, so adding its other channels never fails halfway.
 */
@Service
public class HouseLimits {

    private final int defaultMaxDevices;
    private final int defaultMaxResidents;

    public HouseLimits(@Value("${homeq.limits.max-devices}") int defaultMaxDevices,
                       @Value("${homeq.limits.max-residents}") int defaultMaxResidents) {
        this.defaultMaxDevices = defaultMaxDevices;
        this.defaultMaxResidents = defaultMaxResidents;
    }

    public int maxDevices(HouseModel house) {
        return house.getMaxDevices().orElse(defaultMaxDevices);
    }

    public int maxResidents(HouseModel house) {
        return house.getMaxResidents().orElse(defaultMaxResidents);
    }

    public void checkNewBoard(HouseEntity house, UUID boardKey) {
        long boards = house.getDevices().stream().map(DeviceEntity::boardKey).distinct().count();
        boolean known = house.getDevices().stream().anyMatch(device -> device.boardKey().equals(boardKey));
        int max = house.getMaxDevices() != null ? house.getMaxDevices() : defaultMaxDevices;
        if (!known && boards >= max) {
            throw new HouseLimitException("This house already has its limit of " + max + " devices");
        }
    }

    public void checkNewResident(HouseEntity house) {
        int max = house.getMaxResidents() != null ? house.getMaxResidents() : defaultMaxResidents;
        if (house.getResidents().size() >= max) {
            throw new HouseLimitException("This house already has its limit of " + max + " residents");
        }
    }
}
