package com.bitkulcha.notification_engine.controller;

import com.bitkulcha.notification_engine.api.AdminAnnouncementsApi;
import com.bitkulcha.notification_engine.api.AdminBrokersApi;
import com.bitkulcha.notification_engine.api.AdminHousesApi;
import com.bitkulcha.notification_engine.api.AdminUsersApi;
import com.bitkulcha.notification_engine.domain.enums.HouseFeatureEnum;
import com.bitkulcha.notification_engine.domain.enums.InstallationStatusEnum;
import com.bitkulcha.notification_engine.domain.model.AddressModel;
import com.bitkulcha.notification_engine.domain.model.AddressModelImmtbl;
import com.bitkulcha.notification_engine.domain.model.AnnouncementModel;
import com.bitkulcha.notification_engine.domain.model.BillingAccountModel;
import com.bitkulcha.notification_engine.domain.model.BrokerModel;
import com.bitkulcha.notification_engine.domain.model.DeviceModel;
import com.bitkulcha.notification_engine.domain.model.HouseModel;
import com.bitkulcha.notification_engine.domain.model.Role;
import com.bitkulcha.notification_engine.domain.model.UserModel;
import com.bitkulcha.notification_engine.model.AdminAddOwnerRequestDto;
import com.bitkulcha.notification_engine.model.AdminAddResidentRequestDto;
import com.bitkulcha.notification_engine.model.AdminAddressDto;
import com.bitkulcha.notification_engine.model.AdminBrokerDto;
import com.bitkulcha.notification_engine.model.AdminCreateBrokerRequestDto;
import com.bitkulcha.notification_engine.model.AdminCreateHouseRequestDto;
import com.bitkulcha.notification_engine.model.AdminDeviceDto;
import com.bitkulcha.notification_engine.model.AdminHouseDto;
import com.bitkulcha.notification_engine.model.AdminHouseFeatureDto;
import com.bitkulcha.notification_engine.model.AdminHouseRoleDto;
import com.bitkulcha.notification_engine.model.AdminInstallationStatusDto;
import com.bitkulcha.notification_engine.model.AdminMemberDto;
import com.bitkulcha.notification_engine.model.AdminMoveBrokerRequestDto;
import com.bitkulcha.notification_engine.model.AdminPaymentNoticeRequestDto;
import com.bitkulcha.notification_engine.model.AdminRenameHouseRequestDto;
import com.bitkulcha.notification_engine.model.AdminRoleDto;
import com.bitkulcha.notification_engine.model.AdminSetAnnouncementRequestDto;
import com.bitkulcha.notification_engine.model.AdminSetDisabledRequestDto;
import com.bitkulcha.notification_engine.model.AdminSetFeatureRequestDto;
import com.bitkulcha.notification_engine.model.AdminSetHomeAssistantRequestDto;
import com.bitkulcha.notification_engine.model.AdminSetInstallationRequestDto;
import com.bitkulcha.notification_engine.model.AdminSetLimitsRequestDto;
import com.bitkulcha.notification_engine.model.AdminSetRolesRequestDto;
import com.bitkulcha.notification_engine.model.AdminSuspendHouseRequestDto;
import com.bitkulcha.notification_engine.model.AdminUpdateDeviceRequestDto;
import com.bitkulcha.notification_engine.model.AdminUpdateUserRequestDto;
import com.bitkulcha.notification_engine.model.AdminUserDetailsDto;
import com.bitkulcha.notification_engine.model.AdminUserDto;
import com.bitkulcha.notification_engine.model.AdminUserHouseDto;
import com.bitkulcha.notification_engine.model.AdminUserLookupRequestDto;
import com.bitkulcha.notification_engine.model.AnnouncementDto;
import com.bitkulcha.notification_engine.model.HouseFeatureDto;
import com.bitkulcha.notification_engine.service.AdminService;
import com.bitkulcha.notification_engine.service.AdminUserService;
import com.bitkulcha.notification_engine.service.AnnouncementService;
import com.bitkulcha.notification_engine.service.BillingAccountService;
import com.bitkulcha.notification_engine.service.HouseLimits;
import com.bitkulcha.notification_engine.service.PaymentNoticeService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;

import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
public class AdminController implements AdminHousesApi, AdminUsersApi, AdminBrokersApi, AdminAnnouncementsApi {

    private final AdminService adminService;
    private final AnnouncementService announcementService;
    private final HouseLimits limits;
    private final PaymentNoticeService paymentNoticeService;
    private final AdminUserService adminUserService;
    private final BillingAccountService billingAccountService;

    public AdminController(AdminService adminService, AnnouncementService announcementService, HouseLimits limits,
                           PaymentNoticeService paymentNoticeService, AdminUserService adminUserService,
                           BillingAccountService billingAccountService) {
        this.adminService = adminService;
        this.billingAccountService = billingAccountService;
        this.adminUserService = adminUserService;
        this.announcementService = announcementService;
        this.limits = limits;
        this.paymentNoticeService = paymentNoticeService;
    }

    @Override
    public ResponseEntity<List<AdminHouseDto>> adminListHouses() {
        return ResponseEntity.ok(adminService.listHouses().stream().map(this::toHouse).toList());
    }

    @Override
    public ResponseEntity<AdminHouseDto> adminGetHouse(UUID houseId) {
        return ResponseEntity.ok(toHouse(adminService.getHouse(houseId)));
    }

    @Override
    public ResponseEntity<Void> adminDeleteHouse(UUID houseId) {
        adminService.deleteHouse(houseId);
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<AdminHouseDto> adminAddOwner(UUID houseId, AdminAddOwnerRequestDto adminAddOwnerRequest) {
        return ResponseEntity.ok(toHouse(adminService.addOwner(houseId, adminAddOwnerRequest.getEmail())));
    }

    @Override
    public ResponseEntity<Void> adminRemoveOwner(UUID houseId, UUID userId) {
        adminService.removeOwner(houseId, userId);
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<Void> adminRemoveResident(UUID houseId, UUID userId) {
        adminService.removeResident(houseId, userId);
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<Void> adminRemoveDevice(UUID houseId, UUID deviceId) {
        adminService.removeDevice(houseId, deviceId);
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<List<AdminBrokerDto>> adminListBrokers() {
        return ResponseEntity.ok(adminService.listBrokers().stream().map(AdminController::toBroker).toList());
    }

    @Override
    public ResponseEntity<AdminBrokerDto> adminCreateBroker(AdminCreateBrokerRequestDto request) {
        BrokerModel broker = adminService.createBroker(request.getName(), request.getServer(), request.getUsername(),
                request.getPassword(), request.getSecure());
        return ResponseEntity.status(HttpStatus.CREATED).body(toBroker(broker));
    }

    @Override
    public ResponseEntity<AdminHouseDto> adminMoveHouseBroker(UUID houseId, AdminMoveBrokerRequestDto request) {
        return ResponseEntity.ok(toHouse(adminService.moveHouseBroker(houseId, request.getBrokerId())));
    }

    @Override
    public ResponseEntity<AdminHouseDto> adminSetHouseHomeAssistant(UUID houseId,
                                                                    AdminSetHomeAssistantRequestDto request) {
        return ResponseEntity.ok(toHouse(adminService.setHomeAssistant(houseId, request.getAllowed())));
    }

    @Override
    public ResponseEntity<AdminHouseDto> adminCreateHouse(AdminCreateHouseRequestDto request) {
        HouseModel house = adminService.createHouse(request.getName(), request.getOwnerEmail(),
                toAddress(request.getAddress()), request.getContactNumber());
        return ResponseEntity.status(HttpStatus.CREATED).body(toHouse(house));
    }

    @Override
    public ResponseEntity<AdminHouseDto> adminRenameHouse(UUID houseId, AdminRenameHouseRequestDto request) {
        return ResponseEntity.ok(toHouse(adminService.updateHouse(houseId, request.getName(),
                request.getAddress() == null ? null : toAddress(request.getAddress()), request.getContactNumber())));
    }

    @Override
    public ResponseEntity<List<AdminHouseDto>> adminListInstallations(AdminInstallationStatusDto status) {
        InstallationStatusEnum wanted = status == null ? null : InstallationStatusEnum.valueOf(status.name());
        return ResponseEntity.ok(adminService.installations(wanted).stream().map(this::toHouse).toList());
    }

    @Override
    public ResponseEntity<AdminHouseDto> adminSetInstallation(UUID houseId, AdminSetInstallationRequestDto request) {
        return ResponseEntity.ok(toHouse(adminService.setInstallation(houseId,
                InstallationStatusEnum.valueOf(request.getStatus().name()), request.getScheduledFor(),
                request.getNote())));
    }

    @Override
    public ResponseEntity<AdminHouseDto> adminAddResident(UUID houseId, AdminAddResidentRequestDto request) {
        return ResponseEntity.ok(toHouse(adminService.addResident(houseId, request.getEmail())));
    }

    @Override
    public ResponseEntity<AdminDeviceDto> adminUpdateDevice(UUID houseId, UUID deviceId,
                                                            AdminUpdateDeviceRequestDto request) {
        return ResponseEntity.ok(toDevice(adminService.updateDevice(houseId, deviceId, request.getName(),
                request.getNotifyStatus(), request.getNotifyConnection())));
    }

    @Override
    public ResponseEntity<AdminUserDetailsDto> adminLookupUser(AdminUserLookupRequestDto request) {
        return ResponseEntity.ok(toUserDetails(adminUserService.findByEmail(request.getEmail())));
    }

    @Override
    public ResponseEntity<AdminUserDetailsDto> adminGetUser(UUID userId) {
        return ResponseEntity.ok(toUserDetails(adminUserService.getUser(userId)));
    }

    @Override
    public ResponseEntity<AdminUserDto> adminUpdateUser(UUID userId, AdminUpdateUserRequestDto request) {
        return ResponseEntity.ok(toUser(adminUserService.updateUser(currentUserId(), userId, request.getName(),
                request.getSurname(), request.getCell())));
    }

    @Override
    public ResponseEntity<AdminUserDto> adminSetUserDisabled(UUID userId, AdminSetDisabledRequestDto request) {
        return ResponseEntity.ok(toUser(adminUserService.setDisabled(currentUserId(), userId,
                request.getDisabled())));
    }

    @Override
    public ResponseEntity<AdminHouseDto> adminSendPaymentNotice(UUID houseId, AdminPaymentNoticeRequestDto request) {
        return ResponseEntity.ok(toHouse(paymentNoticeService.send(houseId, request.getMessage())));
    }

    @Override
    public ResponseEntity<AdminHouseDto> adminClearPaymentNotice(UUID houseId) {
        return ResponseEntity.ok(toHouse(paymentNoticeService.clear(houseId)));
    }

    @Override
    public ResponseEntity<AdminHouseDto> adminSuspendHouse(UUID houseId, AdminSuspendHouseRequestDto request) {
        return ResponseEntity.ok(toHouse(adminService.suspendHouse(houseId, request.getMessage())));
    }

    @Override
    public ResponseEntity<AdminHouseDto> adminResumeHouse(UUID houseId) {
        return ResponseEntity.ok(toHouse(adminService.resumeHouse(houseId)));
    }

    @Override
    public ResponseEntity<AdminHouseDto> adminSetHouseFeature(UUID houseId, HouseFeatureDto feature,
                                                              AdminSetFeatureRequestDto request) {
        return ResponseEntity.ok(toHouse(adminService.setFeature(houseId, toFeature(feature), request.getEnabled())));
    }

    @Override
    public ResponseEntity<AdminHouseDto> adminResetHouseFeature(UUID houseId, HouseFeatureDto feature) {
        return ResponseEntity.ok(toHouse(adminService.setFeature(houseId, toFeature(feature), null)));
    }

    @Override
    public ResponseEntity<AdminHouseDto> adminSetHouseLimits(UUID houseId, AdminSetLimitsRequestDto request) {
        return ResponseEntity.ok(toHouse(adminService.setLimits(houseId, request.getMaxDevices(),
                request.getMaxResidents())));
    }

    @Override
    public ResponseEntity<AnnouncementDto> adminGetAnnouncement() {
        return announcementService.current()
                .map(announcement -> ResponseEntity.ok(toAnnouncement(announcement)))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @Override
    public ResponseEntity<AnnouncementDto> adminSetAnnouncement(AdminSetAnnouncementRequestDto request) {
        return ResponseEntity.ok(toAnnouncement(announcementService.set(request.getMessage())));
    }

    @Override
    public ResponseEntity<Void> adminClearAnnouncement() {
        announcementService.clear();
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<List<AdminUserDto>> adminListUsers() {
        return ResponseEntity.ok(adminService.listUsers().stream().map(AdminController::toUser).toList());
    }

    @Override
    public ResponseEntity<AdminUserDto> adminSetRoles(UUID userId, AdminSetRolesRequestDto adminSetRolesRequest) {
        Set<Role> roles = adminSetRolesRequest.getRoles().stream()
                .map(role -> Role.valueOf(role.name()))
                .collect(Collectors.toSet());
        return ResponseEntity.ok(toUser(adminService.setRoles(currentUserId(), userId, roles)));
    }

    private static UUID currentUserId() {
        return (UUID) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
    }

    private static AddressModel toAddress(AdminAddressDto address) {
        return AddressModelImmtbl.builder()
                .line1(address.getLine1())
                .line2(Optional.ofNullable(address.getLine2()))
                .suburb(address.getSuburb())
                .city(address.getCity())
                .postalCode(address.getPostalCode())
                .build();
    }

    private static AdminAddressDto toAddressDto(AddressModel address) {
        return new AdminAddressDto(address.getLine1(), address.getSuburb(), address.getCity(), address.getPostalCode())
                .line2(address.getLine2().orElse(null));
    }

    private static AnnouncementDto toAnnouncement(AnnouncementModel announcement) {
        return new AnnouncementDto(announcement.getId().toString(), announcement.getMessage(),
                announcement.getCreatedAt().atOffset(ZoneOffset.UTC));
    }

    private static HouseFeatureEnum toFeature(HouseFeatureDto feature) {
        return HouseFeatureEnum.valueOf(feature.name());
    }

    private AdminHouseDto toHouse(HouseModel house) {
        return new AdminHouseDto(house.getId().toString(), house.getName(),
                house.getOwners().stream().map(AdminController::toMember).toList(),
                house.getResidents().stream().map(AdminController::toMember).toList(),
                house.getDevices().stream().map(AdminController::toDevice).toList())
                .broker(house.getBroker().map(AdminController::toBroker).orElse(null))
                .pendingBroker(house.getPendingBroker().map(AdminController::toBroker).orElse(null))
                .homeAssistantAllowed(house.isHomeAssistantAllowed())
                .features(Arrays.stream(HouseFeatureEnum.values())
                        .map(feature -> new AdminHouseFeatureDto(HouseFeatureDto.fromValue(feature.name()),
                                house.isEnabled(feature), house.getFeatureOverrides().containsKey(feature)))
                        .toList())
                .maxDevices(limits.maxDevices(house))
                .maxResidents(limits.maxResidents(house))
                .customLimits(house.getMaxDevices().isPresent() || house.getMaxResidents().isPresent())
                .suspendedAt(house.getSuspendedAt().map(t -> t.atOffset(ZoneOffset.UTC)).orElse(null))
                .suspensionMessage(house.getSuspensionMessage().orElse(null))
                .paymentNoticeAt(house.getPaymentNoticeAt().map(t -> t.atOffset(ZoneOffset.UTC)).orElse(null))
                .paymentNoticeMessage(house.getPaymentNoticeMessage().orElse(null))
                .address(house.getAddress().map(AdminController::toAddressDto).orElse(null))
                .contactNumber(house.getContactNumber().orElse(null))
                .installationStatus(AdminInstallationStatusDto.fromValue(house.getInstallationStatus().name()))
                .installationScheduledFor(house.getInstallationScheduledFor().orElse(null))
                .installationNote(house.getInstallationNote().orElse(null))
                .updatedBy(house.getUpdatedBy().map(UUID::toString).orElse(null))
                .updatedAt(house.getUpdatedAt().map(t -> t.atOffset(ZoneOffset.UTC)).orElse(null));
    }

    private static AdminBrokerDto toBroker(BrokerModel broker) {
        return new AdminBrokerDto(broker.getId().toString(), broker.getName(), broker.getServer(),
                broker.getUsername(), broker.isSecure());
    }

    private static AdminMemberDto toMember(UserModel user) {
        return new AdminMemberDto(user.getId().toString(), user.getName(), user.getSurname(), user.getEmail());
    }

    private static AdminDeviceDto toDevice(DeviceModel device) {
        return new AdminDeviceDto(device.getId().toString(), device.getName(), device.getType().name(),
                device.getSetupStatus().name(), device.getSecret().isPresent())
                .status(device.getStatus().orElse(null))
                .boardId(device.getBoardId().orElse(null))
                .connection(device.getConnection().map(Enum::name).orElse(null))
                .lastSeenAt(device.getLastSeenAt().map(t -> t.atOffset(ZoneOffset.UTC)).orElse(null))
                .secretChangePending(device.getPendingSecret().isPresent())
                .brokerChangePending(device.isBrokerChangePending())
                .homeAssistantChangePending(device.isHomeAssistantChangePending())
                .updatedBy(device.getUpdatedBy().map(UUID::toString).orElse(null))
                .updatedAt(device.getUpdatedAt().map(t -> t.atOffset(ZoneOffset.UTC)).orElse(null));
    }

    private AdminUserDetailsDto toUserDetails(UserModel user) {
        List<HouseModel> houses = adminUserService.housesOf(user.getId());
        Map<UUID, BillingAccountModel> accounts =
                billingAccountService.accountsForHouses(houses.stream().map(HouseModel::getId).toList());
        return new AdminUserDetailsDto(toUser(user), houses.stream()
                .map(house -> toUserHouse(house, user.getId(), accounts.get(house.getId())))
                .toList());
    }

    private static AdminUserHouseDto toUserHouse(HouseModel house, UUID userId, BillingAccountModel account) {
        boolean owner = house.getOwners().stream().anyMatch(o -> o.getId().equals(userId));
        return new AdminUserHouseDto(house.getId().toString(), house.getName(),
                owner ? AdminHouseRoleDto.OWNER : AdminHouseRoleDto.RESIDENT, house.getDevices().size(),
                house.isSuspended())
                .paymentNoticeAt(house.getPaymentNoticeAt().map(t -> t.atOffset(ZoneOffset.UTC)).orElse(null))
                .accountId(account == null ? null : account.getId().toString())
                .accountNumber(account == null ? null : account.getAccountNumber())
                .balanceCents(account == null ? null : account.getBalanceCents());
    }

    private static AdminUserDto toUser(UserModel user) {
        return new AdminUserDto(user.getId().toString(), user.getName(), user.getSurname(), user.getEmail(),
                user.getRoles().stream().map(role -> AdminRoleDto.fromValue(role.name())).sorted().toList())
                .cell(user.getCell().orElse(null))
                .disabled(user.getDisabledAt().isPresent())
                .updatedBy(user.getUpdatedBy().map(UUID::toString).orElse(null))
                .updatedAt(user.getUpdatedAt().map(t -> t.atOffset(ZoneOffset.UTC)).orElse(null));
    }
}
