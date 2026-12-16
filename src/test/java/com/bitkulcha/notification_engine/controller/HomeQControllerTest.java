package com.bitkulcha.notification_engine.controller;

import com.bitkulcha.notification_engine.domain.enums.DeviceSetupStatusEnum;
import com.bitkulcha.notification_engine.domain.enums.DeviceTypeEnum;
import com.bitkulcha.notification_engine.domain.enums.HouseFeatureEnum;
import com.bitkulcha.notification_engine.domain.model.AnnouncementModel;
import com.bitkulcha.notification_engine.domain.model.AnnouncementModelImmtbl;
import com.bitkulcha.notification_engine.domain.model.DeviceModel;
import com.bitkulcha.notification_engine.domain.model.DeviceModelImmtbl;
import com.bitkulcha.notification_engine.domain.model.HouseModel;
import com.bitkulcha.notification_engine.domain.model.HouseModelImmtbl;
import com.bitkulcha.notification_engine.domain.model.UserModel;
import com.bitkulcha.notification_engine.domain.model.UserModelImmtbl;
import com.bitkulcha.notification_engine.model.AddResidentRequestDto;
import com.bitkulcha.notification_engine.model.AnnouncementDto;
import com.bitkulcha.notification_engine.model.ClaimDeviceSecretRequestDto;
import com.bitkulcha.notification_engine.model.CommitDeviceSecretRequestDto;
import com.bitkulcha.notification_engine.model.CreateDeviceRequestDto;
import com.bitkulcha.notification_engine.model.CreateHouseRequestDto;
import com.bitkulcha.notification_engine.model.DeviceDto;
import com.bitkulcha.notification_engine.model.DeviceSetupStatusDto;
import com.bitkulcha.notification_engine.model.DeviceTypeDto;
import com.bitkulcha.notification_engine.model.HouseAddressDto;
import com.bitkulcha.notification_engine.model.HouseDetailsDto;
import com.bitkulcha.notification_engine.model.HouseMemberDto;
import com.bitkulcha.notification_engine.model.UpdateDeviceRequestDto;
import com.bitkulcha.notification_engine.service.AnnouncementService;
import com.bitkulcha.notification_engine.service.DeviceOwnerService;
import com.bitkulcha.notification_engine.service.HomeQService;
import com.bitkulcha.notification_engine.service.HouseLimits;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.bitkulcha.notification_engine.HouseFixtures.ADDRESS;
import static com.bitkulcha.notification_engine.HouseFixtures.CONTACT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class HomeQControllerTest {

    @Mock
    private HomeQService homeQService;

    @Mock
    private DeviceOwnerService deviceOwnerService;

    @Mock
    private AnnouncementService announcementService;

    @Spy
    private HouseLimits limits = new HouseLimits(30, 10);

    @InjectMocks
    private HomeQController homeQController;

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void getMyHouses_mapsCurrentUsersHousesToResponse() {
        UUID userId = authenticate();
        UserModel alice = user("Alice");
        UserModel charlie = user("Charlie");
        DeviceModel garage = device("Garage", DeviceTypeEnum.GARAGE_DOOR, "closed", DeviceSetupStatusEnum.ACTIVE);
        HouseModel house = HouseModelImmtbl.builder()
                .id(UUID.randomUUID())
                .name("Greenwood Manor")
                .addOwners(alice)
                .addResidents(charlie)
                .addDevices(garage)
                .putFeatureOverrides(HouseFeatureEnum.SHELLY, false)
                .maxResidents(Optional.of(3))
                .build();
        when(homeQService.getHousesForMember(userId)).thenReturn(List.of(house));

        ResponseEntity<List<HouseDetailsDto>> response = homeQController.getMyHouses();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).singleElement().satisfies(details -> {
            assertThat(details.getId()).isEqualTo(house.getId().toString());
            assertThat(details.getName()).isEqualTo("Greenwood Manor");
            assertThat(details.getOwners()).singleElement().satisfies(owner -> {
                assertThat(owner.getId()).isEqualTo(alice.getId().toString());
                assertThat(owner.getName()).isEqualTo("Alice");
                assertThat(owner.getSurname()).isEqualTo("Smith");
                assertThat(owner.getEmail()).isEqualTo("alice@example.com");
            });
            assertThat(details.getResidents()).extracting(HouseMemberDto::getName).containsExactly("Charlie");
            assertThat(details.getFeatures()).containsExactlyInAnyOrderEntriesOf(
                    Map.of("BLUETOOTH_SETUP", true, "SHELLY", false));
            assertThat(details.getMaxDevices()).isEqualTo(30);
            assertThat(details.getMaxResidents()).isEqualTo(3);
            assertThat(details.getDevices()).singleElement().satisfies(device -> {
                assertThat(device.getId()).isEqualTo(garage.getId().toString());
                assertThat(device.getType()).isEqualTo(DeviceTypeDto.GARAGE_DOOR);
                assertThat(device.getStatus()).isEqualTo("closed");
                assertThat(device.getSetupStatus()).isEqualTo(DeviceSetupStatusDto.ACTIVE);
            });
        });
    }

    @Test
    void getAnnouncement_returnsTheMessageOrNoContent() {
        AnnouncementModel announcement = AnnouncementModelImmtbl.builder()
                .id(UUID.randomUUID())
                .message("Remote control is down until 18:00")
                .createdAt(Instant.parse("2026-12-16T10:00:00Z"))
                .build();
        when(announcementService.current()).thenReturn(Optional.empty(), Optional.of(announcement));

        assertThat(homeQController.getAnnouncement().getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        ResponseEntity<AnnouncementDto> response = homeQController.getAnnouncement();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().getId()).isEqualTo(announcement.getId().toString());
        assertThat(response.getBody().getMessage()).isEqualTo("Remote control is down until 18:00");
    }

    @Test
    void createHouse_createsForCurrentUser_andReturnsCreated() {
        UUID userId = authenticate();
        HouseModel house = HouseModelImmtbl.builder().id(UUID.randomUUID()).name("Greenwood Manor").build();
        when(homeQService.createHouse(userId, "Greenwood Manor", ADDRESS, CONTACT)).thenReturn(house);

        ResponseEntity<HouseDetailsDto> response = homeQController.createHouse(new CreateHouseRequestDto(
                "Greenwood Manor", new HouseAddressDto("12 Oak Street", "Gardens", "Cape Town", "8001"), CONTACT));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody().getId()).isEqualTo(house.getId().toString());
        assertThat(response.getBody().getName()).isEqualTo("Greenwood Manor");
    }

    @Test
    void addDevice_passesRequestFieldsToService_andReturnsCreated() {
        UUID userId = authenticate();
        UUID houseId = UUID.randomUUID();
        DeviceModel light = device("Porch light", DeviceTypeEnum.LIGHT, null, DeviceSetupStatusEnum.ADDED);
        when(homeQService.addDevice(userId, houseId, null, "Porch light", DeviceTypeEnum.LIGHT, null, null, null, null, null, null)).thenReturn(light);

        ResponseEntity<DeviceDto> response = homeQController.addDevice(houseId,
                new CreateDeviceRequestDto("Porch light", DeviceTypeDto.LIGHT));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody().getId()).isEqualTo(light.getId().toString());
        assertThat(response.getBody().getType()).isEqualTo(DeviceTypeDto.LIGHT);
        assertThat(response.getBody().getStatus()).isNull();
        assertThat(response.getBody().getSetupStatus()).isEqualTo(DeviceSetupStatusDto.ADDED);
    }

    @Test
    void addDevice_passesSetupStatusToService() {
        UUID userId = authenticate();
        UUID houseId = UUID.randomUUID();
        DeviceModel light = device("Porch light", DeviceTypeEnum.LIGHT, null, DeviceSetupStatusEnum.ACTIVE);
        when(homeQService.addDevice(userId, houseId, null, "Porch light", DeviceTypeEnum.LIGHT, null,
                DeviceSetupStatusEnum.ACTIVE, null, null, null, null)).thenReturn(light);

        ResponseEntity<DeviceDto> response = homeQController.addDevice(houseId,
                new CreateDeviceRequestDto("Porch light", DeviceTypeDto.LIGHT).setupStatus(DeviceSetupStatusDto.ACTIVE));

        assertThat(response.getBody().getSetupStatus()).isEqualTo(DeviceSetupStatusDto.ACTIVE);
    }

    @Test
    void addDevice_passesIdToService() {
        UUID userId = authenticate();
        UUID houseId = UUID.randomUUID();
        DeviceModel light = device("Porch light", DeviceTypeEnum.LIGHT, null, DeviceSetupStatusEnum.ACTIVE);
        when(homeQService.addDevice(userId, houseId, light.getId(), "Porch light", DeviceTypeEnum.LIGHT, null,
                DeviceSetupStatusEnum.ACTIVE, null, null, null, null)).thenReturn(light);

        ResponseEntity<DeviceDto> response = homeQController.addDevice(houseId,
                new CreateDeviceRequestDto("Porch light", DeviceTypeDto.LIGHT).id(light.getId())
                        .setupStatus(DeviceSetupStatusDto.ACTIVE));

        assertThat(response.getBody().getId()).isEqualTo(light.getId().toString());
    }

    @Test
    void addDevice_passesSecretToService_andReturnsIt() {
        UUID userId = authenticate();
        UUID houseId = UUID.randomUUID();
        String secret = "b".repeat(64);
        DeviceModel light = DeviceModelImmtbl.copyOf(device("Porch light", DeviceTypeEnum.LIGHT, null,
                DeviceSetupStatusEnum.ACTIVE)).withSecret(secret);
        when(homeQService.addDevice(userId, houseId, null, "Porch light", DeviceTypeEnum.LIGHT, null, null, secret, null, null, null))
                .thenReturn(light);

        ResponseEntity<DeviceDto> response = homeQController.addDevice(houseId,
                new CreateDeviceRequestDto("Porch light", DeviceTypeDto.LIGHT).secret(secret));

        assertThat(response.getBody().getSecret()).isEqualTo(secret);
    }

    @Test
    void addDevice_passesHardwareFieldsToService_andPublishesTheOwner() {
        UUID userId = authenticate();
        UUID houseId = UUID.randomUUID();
        UUID hardwareId = UUID.randomUUID();
        DeviceModel light = DeviceModelImmtbl.copyOf(device("Porch light", DeviceTypeEnum.LIGHT, null,
                        DeviceSetupStatusEnum.ACTIVE))
                .withHardwareId(hardwareId).withChannel(1).withBoardId("a1b2c3d4e5f6");
        when(homeQService.addDevice(userId, houseId, null, "Porch light", DeviceTypeEnum.LIGHT, null, null, null,
                hardwareId, 1, "a1b2c3d4e5f6")).thenReturn(light);

        ResponseEntity<DeviceDto> response = homeQController.addDevice(houseId,
                new CreateDeviceRequestDto("Porch light", DeviceTypeDto.LIGHT).hardwareId(hardwareId).channel(1)
                        .boardId("a1b2c3d4e5f6"));

        assertThat(response.getBody().getHardwareId()).isEqualTo(hardwareId.toString());
        assertThat(response.getBody().getChannel()).isEqualTo(1);
        assertThat(response.getBody().getBoardId()).isEqualTo("a1b2c3d4e5f6");
        verify(deviceOwnerService).publishOwner(houseId, light);
    }

    @Test
    void addDevice_withoutBoardId_doesNotPublishAnOwner() {
        UUID userId = authenticate();
        UUID houseId = UUID.randomUUID();
        DeviceModel light = device("Porch light", DeviceTypeEnum.LIGHT, null, DeviceSetupStatusEnum.ADDED);
        when(homeQService.addDevice(userId, houseId, null, "Porch light", DeviceTypeEnum.LIGHT, null, null, null,
                null, null, null)).thenReturn(light);

        homeQController.addDevice(houseId, new CreateDeviceRequestDto("Porch light", DeviceTypeDto.LIGHT));

        verify(deviceOwnerService, never()).publishOwner(any(), any());
    }

    @Test
    void claimDeviceSecret_returnsTheSecretTheDeviceHas() {
        UUID userId = authenticate();
        UUID houseId = UUID.randomUUID();
        DeviceModel gate = DeviceModelImmtbl.copyOf(device("Gate", DeviceTypeEnum.GARAGE_DOOR, null,
                DeviceSetupStatusEnum.ACTIVE)).withSecret("e".repeat(64));
        when(homeQService.claimDeviceSecret(userId, houseId, gate.getId(), "f".repeat(64))).thenReturn(gate);

        ResponseEntity<DeviceDto> response = homeQController.claimDeviceSecret(houseId, gate.getId(),
                new ClaimDeviceSecretRequestDto("f".repeat(64)));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().getSecret()).isEqualTo("e".repeat(64));
    }

    @Test
    void commitDeviceSecret_returnsTheDeviceWithItsSecretAndNextPendingSecret() {
        UUID userId = authenticate();
        UUID houseId = UUID.randomUUID();
        DeviceModel gate = DeviceModelImmtbl.copyOf(device("Gate", DeviceTypeEnum.GARAGE_DOOR, null,
                DeviceSetupStatusEnum.ACTIVE)).withSecret("e".repeat(64)).withPendingSecret("d".repeat(64));
        when(homeQService.commitDeviceSecret(userId, houseId, gate.getId(), "e".repeat(64))).thenReturn(gate);

        ResponseEntity<DeviceDto> response = homeQController.commitDeviceSecret(houseId, gate.getId(),
                new CommitDeviceSecretRequestDto("e".repeat(64)));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().getSecret()).isEqualTo("e".repeat(64));
        assertThat(response.getBody().getPendingSecret()).isEqualTo("d".repeat(64));
    }

    @Test
    void updateDevice_passesRequestFieldsToService_andReturnsOk() {
        UUID userId = authenticate();
        UUID houseId = UUID.randomUUID();
        DeviceModel garage = device("Garage", DeviceTypeEnum.GARAGE_DOOR, "closed", DeviceSetupStatusEnum.ACTIVE);
        when(homeQService.updateDevice(userId, houseId, garage.getId(), "Garage", DeviceTypeEnum.GARAGE_DOOR,
                DeviceSetupStatusEnum.ACTIVE, null, false)).thenReturn(garage);

        ResponseEntity<DeviceDto> response = homeQController.updateDevice(houseId, garage.getId(),
                new UpdateDeviceRequestDto("Garage", DeviceTypeDto.GARAGE_DOOR, DeviceSetupStatusDto.ACTIVE)
                        .notifyConnection(false));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().getNotifyStatus()).isTrue();
        assertThat(response.getBody().getId()).isEqualTo(garage.getId().toString());
        assertThat(response.getBody().getSetupStatus()).isEqualTo(DeviceSetupStatusDto.ACTIVE);
        assertThat(response.getBody().getStatus()).isEqualTo("closed");
    }

    @Test
    void addResident_passesEmailToService_andReturnsCreatedMember() {
        UUID userId = authenticate();
        UUID houseId = UUID.randomUUID();
        UserModel charlie = user("Charlie");
        when(homeQService.addResident(userId, houseId, "charlie@example.com")).thenReturn(charlie);

        ResponseEntity<HouseMemberDto> response = homeQController.addResident(houseId,
                new AddResidentRequestDto("charlie@example.com"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody().getId()).isEqualTo(charlie.getId().toString());
        assertThat(response.getBody().getEmail()).isEqualTo("charlie@example.com");
    }

    @Test
    void removeResident_removesForCurrentUser_andReturnsNoContent() {
        UUID userId = authenticate();
        UUID houseId = UUID.randomUUID();
        UUID residentId = UUID.randomUUID();

        ResponseEntity<Void> response = homeQController.removeResident(houseId, residentId);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        verify(homeQService).removeResident(userId, houseId, residentId);
    }

    private UUID authenticate() {
        UUID userId = UUID.randomUUID();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(userId, null, List.of()));
        return userId;
    }

    private UserModel user(String name) {
        return UserModelImmtbl.builder()
                .id(UUID.randomUUID())
                .name(name)
                .surname("Smith")
                .email(name.toLowerCase() + "@example.com")
                .build();
    }

    private DeviceModel device(String name, DeviceTypeEnum type, String status, DeviceSetupStatusEnum setupStatus) {
        return DeviceModelImmtbl.builder()
                .id(UUID.randomUUID())
                .name(name)
                .type(type)
                .status(Optional.ofNullable(status))
                .setupStatus(setupStatus)
                .build();
    }
}
