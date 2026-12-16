package com.bitkulcha.notification_engine.domain.mapper;

import com.bitkulcha.notification_engine.domain.model.AccountModel;
import com.bitkulcha.notification_engine.domain.model.AccountModelImmtbl;
import com.bitkulcha.notification_engine.domain.model.AddressModel;
import com.bitkulcha.notification_engine.domain.model.AddressModelImmtbl;
import com.bitkulcha.notification_engine.domain.model.BrokerModel;
import com.bitkulcha.notification_engine.domain.model.BrokerModelImmtbl;
import com.bitkulcha.notification_engine.domain.model.DeviceModel;
import com.bitkulcha.notification_engine.domain.model.DeviceModelImmtbl;
import com.bitkulcha.notification_engine.domain.model.HouseModel;
import com.bitkulcha.notification_engine.domain.model.HouseModelImmtbl;
import com.bitkulcha.notification_engine.domain.model.UserModel;
import com.bitkulcha.notification_engine.domain.model.UserModelImmtbl;
import com.bitkulcha.notification_engine.repository.entity.AddressEmbeddable;
import com.bitkulcha.notification_engine.repository.entity.BrokerEntity;
import com.bitkulcha.notification_engine.repository.entity.CredentialEntity;
import com.bitkulcha.notification_engine.repository.entity.DeviceEntity;
import com.bitkulcha.notification_engine.repository.entity.HouseEntity;
import com.bitkulcha.notification_engine.repository.entity.UserEntity;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

public final class EntityModelMapper {

    private EntityModelMapper() {
    }

    public static UserModel toModel(UserEntity user) {
        return UserModelImmtbl.builder()
                .id(user.getId())
                .name(user.getName())
                .surname(user.getSurname())
                .email(user.getEmail())
                .cell(Optional.ofNullable(user.getCell()))
                .roles(user.getRoles())
                .disabledAt(Optional.ofNullable(user.getDisabledAt()))
                .updatedBy(Optional.ofNullable(user.getUpdatedBy()))
                .updatedAt(Optional.ofNullable(user.getUpdatedAt()))
                .build();
    }

    public static AccountModel toModel(CredentialEntity credential) {
        return AccountModelImmtbl.builder()
                .username(credential.getUsername())
                .user(toModel(credential.getUser()))
                .build();
    }

    public static DeviceModel toModel(DeviceEntity device) {
        return DeviceModelImmtbl.builder()
                .id(device.getId())
                .name(device.getName())
                .type(device.getType())
                .status(Optional.ofNullable(device.getStatus()))
                .setupStatus(device.getSetupStatus())
                .secret(Optional.ofNullable(device.getSecret()))
                .pendingSecret(Optional.ofNullable(device.getPendingSecret()))
                .isBrokerChangePending(device.isBrokerChangePending())
                .isHomeAssistantChangePending(device.isHomeAssistantChangePending())
                .hardwareId(Optional.ofNullable(device.getHardwareId()))
                .channel(Optional.ofNullable(device.getChannel()))
                .boardId(Optional.ofNullable(device.getBoardId()))
                .notifyStatus(Optional.ofNullable(device.getNotifyStatus()))
                .notifyConnection(Optional.ofNullable(device.getNotifyConnection()))
                .connection(Optional.ofNullable(device.getConnection()))
                .lastSeenAt(Optional.ofNullable(device.getLastSeenAt()))
                .updatedBy(Optional.ofNullable(device.getUpdatedBy()))
                .updatedAt(Optional.ofNullable(device.getUpdatedAt()))
                .build();
    }

    public static HouseModel toModel(HouseEntity house) {
        return HouseModelImmtbl.builder()
                .id(house.getId())
                .name(house.getName())
                .owners(toUserModels(house.getOwners()))
                .residents(toUserModels(house.getResidents()))
                .devices(house.getDevices().stream()
                        .sorted(Comparator.comparing(DeviceEntity::getName))
                        .map(EntityModelMapper::toModel)
                        .toList())
                .broker(Optional.ofNullable(house.getBroker()).map(EntityModelMapper::toModel))
                .pendingBroker(Optional.ofNullable(house.getPendingBroker()).map(EntityModelMapper::toModel))
                .isHomeAssistantAllowed(house.isHomeAssistantAllowed())
                .featureOverrides(house.getFeatures())
                .maxDevices(Optional.ofNullable(house.getMaxDevices()))
                .maxResidents(Optional.ofNullable(house.getMaxResidents()))
                .suspendedAt(Optional.ofNullable(house.getSuspendedAt()))
                .suspensionMessage(Optional.ofNullable(house.getSuspensionMessage()))
                .paymentNoticeAt(Optional.ofNullable(house.getPaymentNoticeAt()))
                .paymentNoticeMessage(Optional.ofNullable(house.getPaymentNoticeMessage()))
                .address(toModel(house.getAddress()))
                .contactNumber(Optional.ofNullable(house.getContactNumber()))
                .installationStatus(house.getInstallationStatus())
                .installationScheduledFor(Optional.ofNullable(house.getInstallationScheduledFor()))
                .installationNote(Optional.ofNullable(house.getInstallationNote()))
                .updatedBy(Optional.ofNullable(house.getUpdatedBy()))
                .updatedAt(Optional.ofNullable(house.getUpdatedAt()))
                .build();
    }

    public static Optional<AddressModel> toModel(AddressEmbeddable address) {
        if (address == null || address.getLine1() == null) return Optional.empty();
        return Optional.of(AddressModelImmtbl.builder()
                .line1(address.getLine1())
                .line2(Optional.ofNullable(address.getLine2()))
                .suburb(address.getSuburb())
                .city(address.getCity())
                .postalCode(address.getPostalCode())
                .build());
    }

    public static AddressEmbeddable toEmbeddable(AddressModel address) {
        AddressEmbeddable embeddable = new AddressEmbeddable();
        embeddable.setLine1(address.getLine1().strip());
        embeddable.setLine2(address.getLine2().map(String::strip).filter(line -> !line.isEmpty()).orElse(null));
        embeddable.setSuburb(address.getSuburb().strip());
        embeddable.setCity(address.getCity().strip());
        embeddable.setPostalCode(address.getPostalCode().strip());
        return embeddable;
    }

    public static BrokerModel toModel(BrokerEntity broker) {
        return BrokerModelImmtbl.builder()
                .id(broker.getId())
                .name(broker.getName())
                .server(broker.getServer())
                .username(broker.getUsername())
                .password(broker.getPassword())
                .isSecure(broker.getSecure())
                .build();
    }

    private static List<UserModel> toUserModels(Collection<UserEntity> users) {
        return users.stream()
                .sorted(Comparator.comparing(UserEntity::getName).thenComparing(UserEntity::getSurname))
                .map(EntityModelMapper::toModel)
                .toList();
    }
}
