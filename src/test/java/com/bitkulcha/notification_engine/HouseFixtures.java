package com.bitkulcha.notification_engine;

import com.bitkulcha.notification_engine.domain.model.AddressModel;
import com.bitkulcha.notification_engine.domain.model.AddressModelImmtbl;

/** A made-up address and contact number for tests that need a house. */
public final class HouseFixtures {

    public static final AddressModel ADDRESS = AddressModelImmtbl.builder()
            .line1("12 Oak Street")
            .suburb("Gardens")
            .city("Cape Town")
            .postalCode("8001")
            .build();
    public static final String CONTACT = "082 000 0000";

    private HouseFixtures() {
    }
}
