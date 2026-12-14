package com.bitkulcha.notification_engine.service;

import com.bitkulcha.notification_engine.repository.entity.BrokerEntity;
import com.bitkulcha.notification_engine.repository.entity.DeviceEntity;
import com.bitkulcha.notification_engine.repository.entity.HouseEntity;
import org.springframework.stereotype.Service;

/**
 * Moves a house to another broker without sending broker logins over MQTT: every device waits until a member's app
 * on the local network moves it, and the house switches once none is left waiting.
 */
@Service
public class HouseBrokerMove {

    public void start(HouseEntity house, BrokerEntity broker) {
        house.setPendingBroker(broker);
        house.getDevices().forEach(device -> device.setBrokerChangePending(true));
        finishIfMoved(house);
    }

    /** A device set up while the house is moving got the old broker, so it has to be moved too. */
    public void waitForMove(HouseEntity house, DeviceEntity device) {
        if (house.getPendingBroker() != null) device.setBrokerChangePending(true);
    }

    public void moved(HouseEntity house, DeviceEntity device) {
        house.boardOf(device).forEach(channel -> channel.setBrokerChangePending(false));
        finishIfMoved(house);
    }

    public void finishIfMoved(HouseEntity house) {
        if (house.getPendingBroker() == null) return;
        if (house.getDevices().stream().anyMatch(DeviceEntity::isBrokerChangePending)) return;
        house.setBroker(house.getPendingBroker());
        house.setPendingBroker(null);
    }
}
