package com.bitkulcha.notification_engine.service;

import java.util.UUID;

/** A house was made and is waiting for a technician to install its devices. */
public record HouseCreatedEvent(UUID houseId) {
}
