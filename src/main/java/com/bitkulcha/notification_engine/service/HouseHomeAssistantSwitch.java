package com.bitkulcha.notification_engine.service;

import com.bitkulcha.notification_engine.repository.entity.DeviceEntity;
import com.bitkulcha.notification_engine.repository.entity.HouseEntity;
import org.springframework.stereotype.Service;

/**
 * Turns Home Assistant on or off for a house's homeQ boards without sending anything over MQTT: every board waits until
 * a member's app on the local network switches it. Shelly devices run their own firmware and are left alone.
 */
@Service
public class HouseHomeAssistantSwitch {

    public void set(HouseEntity house, boolean allowed) {
        if (house.isHomeAssistantAllowed() == allowed) return;
        house.setHomeAssistantAllowed(allowed);
        house.getDevices().forEach(device -> device.setHomeAssistantChangePending(isHomeqBoard(device)));
    }

    /** A board set up while Home Assistant is off has to be told so, in case an owner gives it a login later. */
    public void waitForChange(HouseEntity house, DeviceEntity device) {
        if (!house.isHomeAssistantAllowed() && isHomeqBoard(device)) device.setHomeAssistantChangePending(true);
    }

    /** False when the board was switched to a setting the house no longer has, so the app has to switch it again. */
    public boolean changed(HouseEntity house, DeviceEntity device, boolean allowed) {
        if (house.isHomeAssistantAllowed() != allowed) return false;
        house.boardOf(device).forEach(channel -> channel.setHomeAssistantChangePending(false));
        return true;
    }

    private static boolean isHomeqBoard(DeviceEntity device) {
        return device.getBoardId() == null || !device.getBoardId().startsWith(HomeQService.SHELLY_BOARD_PREFIX);
    }
}
