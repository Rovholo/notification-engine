package com.bitkulcha.notification_engine.domain.model;

import com.bitkulcha.notification_engine.domain.enums.HouseFeatureEnum;
import com.bitkulcha.notification_engine.domain.enums.InstallationStatusEnum;
import org.immutables.value.Value;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Value.Immutable
public interface HouseModel {
    UUID getId();
    String getName();
    List<UserModel> getOwners();
    List<UserModel> getResidents();
    List<DeviceModel> getDevices();
    Optional<BrokerModel> getBroker();
    Optional<BrokerModel> getPendingBroker();

    @Value.Default
    default boolean isHomeAssistantAllowed() {
        return true;
    }

    /** Only the features an admin set for this house. */
    Map<HouseFeatureEnum, Boolean> getFeatureOverrides();
    Optional<Integer> getMaxDevices();
    Optional<Integer> getMaxResidents();
    Optional<Instant> getSuspendedAt();
    Optional<String> getSuspensionMessage();
    Optional<Instant> getPaymentNoticeAt();
    Optional<String> getPaymentNoticeMessage();
    /** Missing for houses made before addresses were asked for. */
    Optional<AddressModel> getAddress();
    Optional<String> getContactNumber();

    @Value.Default
    default InstallationStatusEnum getInstallationStatus() {
        return InstallationStatusEnum.INSTALLED;
    }

    Optional<LocalDate> getInstallationScheduledFor();
    Optional<String> getInstallationNote();
    /** Who changed it last: empty when the service did, or before this was recorded. */
    Optional<UUID> getUpdatedBy();
    Optional<Instant> getUpdatedAt();

    default boolean isSuspended() {
        return getSuspendedAt().isPresent();
    }

    default boolean isEnabled(HouseFeatureEnum feature) {
        return getFeatureOverrides().getOrDefault(feature, feature.isEnabledByDefault());
    }
}
