package com.bitkulcha.notification_engine.controller;

import com.bitkulcha.notification_engine.api.AdminApi;
import com.bitkulcha.notification_engine.domain.model.BrokerModel;
import com.bitkulcha.notification_engine.domain.model.DeviceModel;
import com.bitkulcha.notification_engine.domain.model.HouseModel;
import com.bitkulcha.notification_engine.domain.model.Role;
import com.bitkulcha.notification_engine.domain.model.UserModel;
import com.bitkulcha.notification_engine.model.AdminAddOwnerRequestDto;
import com.bitkulcha.notification_engine.model.AdminBrokerDto;
import com.bitkulcha.notification_engine.model.AdminCreateBrokerRequestDto;
import com.bitkulcha.notification_engine.model.AdminDeviceDto;
import com.bitkulcha.notification_engine.model.AdminHouseDto;
import com.bitkulcha.notification_engine.model.AdminMemberDto;
import com.bitkulcha.notification_engine.model.AdminMoveBrokerRequestDto;
import com.bitkulcha.notification_engine.model.AdminRoleDto;
import com.bitkulcha.notification_engine.model.AdminSetRolesRequestDto;
import com.bitkulcha.notification_engine.model.AdminUserDto;
import com.bitkulcha.notification_engine.service.AdminService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;

import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
public class AdminController implements AdminApi {

    private final AdminService adminService;

    public AdminController(AdminService adminService) {
        this.adminService = adminService;
    }

    @Override
    public ResponseEntity<List<AdminHouseDto>> adminListHouses() {
        return ResponseEntity.ok(adminService.listHouses().stream().map(AdminController::toHouse).toList());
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

    private static AdminHouseDto toHouse(HouseModel house) {
        return new AdminHouseDto(house.getId().toString(), house.getName(),
                house.getOwners().stream().map(AdminController::toMember).toList(),
                house.getResidents().stream().map(AdminController::toMember).toList(),
                house.getDevices().stream().map(AdminController::toDevice).toList())
                .broker(house.getBroker().map(AdminController::toBroker).orElse(null))
                .pendingBroker(house.getPendingBroker().map(AdminController::toBroker).orElse(null));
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
                .brokerChangePending(device.isBrokerChangePending());
    }

    private static AdminUserDto toUser(UserModel user) {
        return new AdminUserDto(user.getId().toString(), user.getName(), user.getSurname(), user.getEmail(),
                user.getRoles().stream().map(role -> AdminRoleDto.fromValue(role.name())).sorted().toList());
    }
}
