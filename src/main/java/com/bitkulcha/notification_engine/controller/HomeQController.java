package com.bitkulcha.notification_engine.controller;


import com.bitkulcha.notification_engine.api.HomeqApi;
import com.bitkulcha.notification_engine.domain.enums.DeviceSetupStatusEnum;
import com.bitkulcha.notification_engine.domain.enums.DeviceTypeEnum;
import com.bitkulcha.notification_engine.domain.enums.HouseFeatureEnum;
import com.bitkulcha.notification_engine.domain.model.AddressModel;
import com.bitkulcha.notification_engine.domain.model.AddressModelImmtbl;
import com.bitkulcha.notification_engine.domain.model.AnnouncementModel;
import com.bitkulcha.notification_engine.domain.model.BrokerModel;
import com.bitkulcha.notification_engine.domain.model.DeviceModel;
import com.bitkulcha.notification_engine.domain.model.HouseModel;
import com.bitkulcha.notification_engine.domain.model.UserModel;
import com.bitkulcha.notification_engine.model.AddResidentRequestDto;
import com.bitkulcha.notification_engine.model.AnnouncementDto;
import com.bitkulcha.notification_engine.model.ClaimDeviceSecretRequestDto;
import com.bitkulcha.notification_engine.model.CommitDeviceBrokerRequestDto;
import com.bitkulcha.notification_engine.model.CommitDeviceHomeAssistantRequestDto;
import com.bitkulcha.notification_engine.model.CommitDeviceSecretRequestDto;
import com.bitkulcha.notification_engine.model.CreateDeviceRequestDto;
import com.bitkulcha.notification_engine.model.CreateHouseRequestDto;
import com.bitkulcha.notification_engine.model.DeviceConnectionDto;
import com.bitkulcha.notification_engine.model.DeviceDto;
import com.bitkulcha.notification_engine.model.DeviceSetupStatusDto;
import com.bitkulcha.notification_engine.model.DeviceTypeDto;
import com.bitkulcha.notification_engine.model.HouseAddressDto;
import com.bitkulcha.notification_engine.model.HouseBrokerDto;
import com.bitkulcha.notification_engine.model.HouseDetailsDto;
import com.bitkulcha.notification_engine.model.HouseMemberDto;
import com.bitkulcha.notification_engine.model.InstallationStatusDto;
import com.bitkulcha.notification_engine.model.UpdateDeviceRequestDto;
import com.bitkulcha.notification_engine.service.AnnouncementService;
import com.bitkulcha.notification_engine.service.DeviceOwnerService;
import com.bitkulcha.notification_engine.service.HomeQService;
import com.bitkulcha.notification_engine.service.HouseLimits;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;

import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
public class HomeQController implements HomeqApi {

    final HomeQService homeQService;
    final DeviceOwnerService deviceOwnerService;

    final AnnouncementService announcementService;
    final HouseLimits limits;

    public HomeQController(HomeQService homeQService, DeviceOwnerService deviceOwnerService,
                           AnnouncementService announcementService, HouseLimits limits) {
        this.homeQService = homeQService;
        this.deviceOwnerService = deviceOwnerService;
        this.announcementService = announcementService;
        this.limits = limits;
    }

    @Override
    public ResponseEntity<HouseDetailsDto> updateHouse(UUID houseId, CreateHouseRequestDto request) {
        return ResponseEntity.ok(toHouseDetails(homeQService.updateHouse(currentUserId(), houseId, request.getName(),
                toAddress(request.getAddress()), request.getContactNumber())));
    }

    @Override
    public ResponseEntity<AnnouncementDto> getAnnouncement() {
        return announcementService.current()
                .map(announcement -> ResponseEntity.ok(toAnnouncement(announcement)))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @Override
    public ResponseEntity<List<HouseDetailsDto>> getMyHouses() {
        List<HouseDetailsDto> houses = homeQService.getHousesForMember(currentUserId()).stream()
                .map(this::toHouseDetails)
                .toList();
        return ResponseEntity.ok(houses);
    }

    @Override
    public ResponseEntity<HouseDetailsDto> createHouse(CreateHouseRequestDto createHouseRequest) {
        HouseModel house = homeQService.createHouse(currentUserId(), createHouseRequest.getName(),
                toAddress(createHouseRequest.getAddress()), createHouseRequest.getContactNumber());
        return ResponseEntity.status(HttpStatus.CREATED).body(toHouseDetails(house));
    }

    @Override
    public ResponseEntity<DeviceDto> addDevice(UUID houseId, CreateDeviceRequestDto createDeviceRequest) {
        DeviceSetupStatusDto setupStatus = createDeviceRequest.getSetupStatus();
        DeviceModel device = homeQService.addDevice(currentUserId(), houseId, createDeviceRequest.getId(),
                createDeviceRequest.getName(),
                DeviceTypeEnum.valueOf(createDeviceRequest.getType().name()), createDeviceRequest.getStatus(),
                setupStatus == null ? null : DeviceSetupStatusEnum.valueOf(setupStatus.name()),
                createDeviceRequest.getSecret(), createDeviceRequest.getHardwareId(), createDeviceRequest.getChannel(),
                createDeviceRequest.getBoardId());
        if (createDeviceRequest.getBoardId() != null) deviceOwnerService.publishOwner(houseId, device);
        return ResponseEntity.status(HttpStatus.CREATED).body(toDevice(device));
    }

    @Override
    public ResponseEntity<DeviceDto> updateDevice(UUID houseId, UUID deviceId, UpdateDeviceRequestDto updateDeviceRequest) {
        DeviceModel device = homeQService.updateDevice(currentUserId(), houseId, deviceId, updateDeviceRequest.getName(),
                DeviceTypeEnum.valueOf(updateDeviceRequest.getType().name()),
                DeviceSetupStatusEnum.valueOf(updateDeviceRequest.getSetupStatus().name()),
                updateDeviceRequest.getNotifyStatus(), updateDeviceRequest.getNotifyConnection());
        return ResponseEntity.ok(toDevice(device));
    }

    @Override
    public ResponseEntity<DeviceDto> claimDeviceSecret(UUID houseId, UUID deviceId,
                                                       ClaimDeviceSecretRequestDto claimDeviceSecretRequest) {
        DeviceModel device = homeQService.claimDeviceSecret(currentUserId(), houseId, deviceId,
                claimDeviceSecretRequest.getSecret());
        return ResponseEntity.ok(toDevice(device));
    }

    @Override
    public ResponseEntity<DeviceDto> commitDeviceSecret(UUID houseId, UUID deviceId,
                                                        CommitDeviceSecretRequestDto commitDeviceSecretRequest) {
        DeviceModel device = homeQService.commitDeviceSecret(currentUserId(), houseId, deviceId,
                commitDeviceSecretRequest.getSecret());
        return ResponseEntity.ok(toDevice(device));
    }

    @Override
    public ResponseEntity<DeviceDto> commitDeviceBroker(UUID houseId, UUID deviceId,
                                                        CommitDeviceBrokerRequestDto commitDeviceBrokerRequest) {
        DeviceModel device = homeQService.commitDeviceBroker(currentUserId(), houseId, deviceId,
                commitDeviceBrokerRequest.getBrokerId());
        return ResponseEntity.ok(toDevice(device));
    }

    @Override
    public ResponseEntity<DeviceDto> commitDeviceHomeAssistant(
            UUID houseId, UUID deviceId, CommitDeviceHomeAssistantRequestDto commitDeviceHomeAssistantRequest) {
        DeviceModel device = homeQService.commitDeviceHomeAssistant(currentUserId(), houseId, deviceId,
                commitDeviceHomeAssistantRequest.getAllowed());
        return ResponseEntity.ok(toDevice(device));
    }

    @Override
    public ResponseEntity<HouseMemberDto> addResident(UUID houseId, AddResidentRequestDto addResidentRequest) {
        UserModel resident = homeQService.addResident(currentUserId(), houseId, addResidentRequest.getEmail());
        return ResponseEntity.status(HttpStatus.CREATED).body(toHouseMember(resident));
    }

    @Override
    public ResponseEntity<Void> removeResident(UUID houseId, UUID userId) {
        homeQService.removeResident(currentUserId(), houseId, userId);
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<Void> leaveHouse(UUID houseId) {
        homeQService.leaveHouse(currentUserId(), houseId);
        return ResponseEntity.noContent().build();
    }

    private static UUID currentUserId() {
        return (UUID) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
    }

    private static AddressModel toAddress(HouseAddressDto address) {
        return AddressModelImmtbl.builder()
                .line1(address.getLine1())
                .line2(Optional.ofNullable(address.getLine2()))
                .suburb(address.getSuburb())
                .city(address.getCity())
                .postalCode(address.getPostalCode())
                .build();
    }

    private static HouseAddressDto toAddressDto(AddressModel address) {
        return new HouseAddressDto(address.getLine1(), address.getSuburb(), address.getCity(), address.getPostalCode())
                .line2(address.getLine2().orElse(null));
    }

    private static AnnouncementDto toAnnouncement(AnnouncementModel announcement) {
        return new AnnouncementDto(announcement.getId().toString(), announcement.getMessage(),
                announcement.getCreatedAt().atOffset(ZoneOffset.UTC));
    }

    private HouseDetailsDto toHouseDetails(HouseModel house) {
        return new HouseDetailsDto(
                house.getId().toString(),
                house.getName(),
                house.getOwners().stream().map(HomeQController::toHouseMember).toList(),
                house.getResidents().stream().map(HomeQController::toHouseMember).toList(),
                house.getDevices().stream().map(HomeQController::toDevice).toList())
                .broker(house.getBroker().map(HomeQController::toHouseBroker).orElse(null))
                .pendingBroker(house.getPendingBroker().map(HomeQController::toHouseBroker).orElse(null))
                .homeAssistantAllowed(house.isHomeAssistantAllowed())
                .features(Arrays.stream(HouseFeatureEnum.values())
                        .collect(Collectors.toMap(Enum::name, house::isEnabled)))
                .maxDevices(limits.maxDevices(house))
                .maxResidents(limits.maxResidents(house))
                .suspended(house.isSuspended())
                .suspensionMessage(house.getSuspensionMessage().orElse(null))
                .paymentNotice(house.getPaymentNoticeMessage().orElse(null))
                .address(house.getAddress().map(HomeQController::toAddressDto).orElse(null))
                .contactNumber(house.getContactNumber().orElse(null))
                .installationStatus(InstallationStatusDto.fromValue(house.getInstallationStatus().name()))
                .installationScheduledFor(house.getInstallationScheduledFor().orElse(null));
    }

    private static HouseBrokerDto toHouseBroker(BrokerModel broker) {
        return new HouseBrokerDto(broker.getId().toString(), broker.getServer(), broker.getUsername(),
                broker.getPassword(), broker.isSecure());
    }

    private static HouseMemberDto toHouseMember(UserModel user) {
        return new HouseMemberDto(user.getId().toString(), user.getName(), user.getSurname(), user.getEmail());
    }

    private static DeviceDto toDevice(DeviceModel device) {
        return new DeviceDto(device.getId().toString(), device.getName(), DeviceTypeDto.fromValue(device.getType().name()),
                DeviceSetupStatusDto.fromValue(device.getSetupStatus().name()))
                .status(device.getStatus().orElse(null))
                .secret(device.getSecret().orElse(null))
                .pendingSecret(device.getPendingSecret().orElse(null))
                .brokerChangePending(device.isBrokerChangePending())
                .homeAssistantChangePending(device.isHomeAssistantChangePending())
                .hardwareId(device.getHardwareId().map(UUID::toString).orElse(null))
                .channel(device.getChannel().orElse(null))
                .boardId(device.getBoardId().orElse(null))
                .notifyStatus(device.notifiesStatus())
                .notifyConnection(device.notifiesConnection())
                .connection(device.getConnection().map(c -> DeviceConnectionDto.fromValue(c.name())).orElse(null))
                .lastSeenAt(device.getLastSeenAt().map(t -> t.atOffset(ZoneOffset.UTC)).orElse(null));
    }
}
