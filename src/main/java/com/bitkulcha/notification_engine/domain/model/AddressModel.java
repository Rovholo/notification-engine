package com.bitkulcha.notification_engine.domain.model;

import org.immutables.value.Value;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

@Value.Immutable
public interface AddressModel {
    String getLine1();
    Optional<String> getLine2();
    String getSuburb();
    String getCity();
    String getPostalCode();

    /** The address as it is written on an envelope. */
    default List<String> lines() {
        return Stream.of(Optional.of(getLine1()), getLine2(), Optional.of(getSuburb()),
                        Optional.of(getCity() + " " + getPostalCode()))
                .flatMap(Optional::stream)
                .toList();
    }
}
