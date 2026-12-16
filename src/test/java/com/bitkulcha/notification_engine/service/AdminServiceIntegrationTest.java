package com.bitkulcha.notification_engine.service;

import com.bitkulcha.notification_engine.domain.enums.DeviceSetupStatusEnum;
import com.bitkulcha.notification_engine.domain.enums.DeviceTypeEnum;
import com.bitkulcha.notification_engine.domain.enums.HouseFeatureEnum;
import com.bitkulcha.notification_engine.domain.model.AnnouncementModel;
import com.bitkulcha.notification_engine.domain.model.BrokerModel;
import com.bitkulcha.notification_engine.domain.model.DeviceModel;
import com.bitkulcha.notification_engine.domain.model.HouseModel;
import com.bitkulcha.notification_engine.domain.model.PushMessageModel;
import com.bitkulcha.notification_engine.domain.model.Role;
import com.bitkulcha.notification_engine.domain.model.UserModel;
import com.bitkulcha.notification_engine.exception.BrokerMoveConflictException;
import com.bitkulcha.notification_engine.exception.BrokerNotFoundException;
import com.bitkulcha.notification_engine.exception.FeatureDisabledException;
import com.bitkulcha.notification_engine.exception.HomeAssistantConflictException;
import com.bitkulcha.notification_engine.exception.HouseLimitException;
import com.bitkulcha.notification_engine.exception.HouseMemberConflictException;
import com.bitkulcha.notification_engine.exception.HouseSuspendedException;
import com.bitkulcha.notification_engine.exception.HouseNotFoundException;
import com.bitkulcha.notification_engine.exception.RoleConflictException;
import com.bitkulcha.notification_engine.exception.UserNotFoundException;
import com.bitkulcha.notification_engine.repository.BrokerRepository;
import com.bitkulcha.notification_engine.repository.UserRepository;
import com.bitkulcha.notification_engine.repository.entity.BrokerEntity;
import com.bitkulcha.notification_engine.repository.entity.UserEntity;
import com.bitkulcha.notification_engine.security.RefreshTokenService;
import com.github.f4b6a3.uuid.UuidCreator;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:homeq-admin-test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "mqtt.broker-name=main",
        "homeq.limits.max-devices=30",
        "homeq.limits.max-residents=10"
})
@Import({AdminService.class, HomeQService.class, DeviceSecretRotation.class, HouseBrokerMove.class,
        HouseHomeAssistantSwitch.class, HouseLimits.class, AnnouncementService.class, BrokerService.class,
        PaymentNoticeService.class, AdminUserService.class})
class AdminServiceIntegrationTest {

    @Autowired
    private AdminService adminService;

    @Autowired
    private HomeQService homeQService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private BrokerRepository brokerRepository;

    @Autowired
    private AnnouncementService announcementService;

    @Autowired
    private PaymentNoticeService paymentNoticeService;

    @MockitoBean
    private FirebaseService firebaseService;

    @MockitoBean
    private RefreshTokenService refreshTokenService;

    @Autowired
    private AdminUserService adminUserService;

    @Autowired
    private HouseLimits limits;

    @Autowired
    private EntityManager entityManager;

    @Test
    void addOwner_movesAResidentToOwnerAndRejectsExistingOwners() {
        UUID aliceId = userRepository.save(newUser("Alice")).getId();
        UUID charlieId = userRepository.save(newUser("Charlie")).getId();
        HouseModel house = homeQService.createHouse(aliceId, "Greenwood Manor");
        homeQService.addResident(aliceId, house.getId(), "charlie@example.com");
        flush();

        HouseModel updated = adminService.addOwner(house.getId(), " Charlie@Example.com ");
        flush();

        assertThat(updated.getOwners()).extracting(UserModel::getId).containsExactlyInAnyOrder(aliceId, charlieId);
        assertThat(updated.getResidents()).isEmpty();
        assertThatThrownBy(() -> adminService.addOwner(house.getId(), "alice@example.com"))
                .isInstanceOf(HouseMemberConflictException.class);
        assertThatThrownBy(() -> adminService.addOwner(house.getId(), "nobody@example.com"))
                .isInstanceOf(UserNotFoundException.class);
        assertThatThrownBy(() -> adminService.addOwner(UUID.randomUUID(), "alice@example.com"))
                .isInstanceOf(HouseNotFoundException.class);
    }

    @Test
    void removeOwner_keepsTheLastOwnerAndMovesTheBoardsToNewSecrets() {
        UUID aliceId = userRepository.save(newUser("Alice")).getId();
        UUID bobId = userRepository.save(newUser("Bob")).getId();
        HouseModel house = homeQService.createHouse(aliceId, "Greenwood Manor");
        homeQService.addDevice(aliceId, house.getId(), null, "Garage", DeviceTypeEnum.GARAGE_DOOR, null,
                DeviceSetupStatusEnum.ACTIVE, "a".repeat(64), null, null, null);
        adminService.addOwner(house.getId(), "bob@example.com");
        flush();

        adminService.removeOwner(house.getId(), bobId);
        flush();

        HouseModel loaded = adminService.getHouse(house.getId());
        assertThat(loaded.getOwners()).extracting(UserModel::getId).containsExactly(aliceId);
        assertThat(loaded.getDevices().getFirst().getPendingSecret()).isPresent();
        assertThatThrownBy(() -> adminService.removeOwner(house.getId(), aliceId))
                .isInstanceOf(HouseMemberConflictException.class);
        assertThatThrownBy(() -> adminService.removeOwner(house.getId(), bobId))
                .isInstanceOf(UserNotFoundException.class);
    }

    @Test
    void removeResident_removesThemAndMovesTheBoardsToNewSecrets() {
        UUID aliceId = userRepository.save(newUser("Alice")).getId();
        UUID charlieId = userRepository.save(newUser("Charlie")).getId();
        HouseModel house = homeQService.createHouse(aliceId, "Greenwood Manor");
        homeQService.addDevice(aliceId, house.getId(), null, "Garage", DeviceTypeEnum.GARAGE_DOOR, null,
                DeviceSetupStatusEnum.ACTIVE, "a".repeat(64), null, null, null);
        homeQService.addResident(aliceId, house.getId(), "charlie@example.com");
        flush();

        adminService.removeResident(house.getId(), charlieId);
        flush();

        HouseModel loaded = adminService.getHouse(house.getId());
        assertThat(loaded.getResidents()).isEmpty();
        assertThat(loaded.getDevices().getFirst().getPendingSecret()).isPresent();
        assertThatThrownBy(() -> adminService.removeResident(house.getId(), charlieId))
                .isInstanceOf(UserNotFoundException.class);
    }

    @Test
    void deleteHouse_removesItWithItsDevices() {
        UUID aliceId = userRepository.save(newUser("Alice")).getId();
        HouseModel house = homeQService.createHouse(aliceId, "Greenwood Manor");
        homeQService.addDevice(aliceId, house.getId(), null, "Garage", DeviceTypeEnum.GARAGE_DOOR, null,
                DeviceSetupStatusEnum.ACTIVE, null, null, null, null);
        flush();

        adminService.deleteHouse(house.getId());
        flush();

        assertThat(adminService.listHouses()).isEmpty();
        assertThat(homeQService.getHousesForMember(aliceId)).isEmpty();
        assertThatThrownBy(() -> adminService.deleteHouse(house.getId())).isInstanceOf(HouseNotFoundException.class);
    }

    @Test
    void setRoles_grantsAndRevokesButNotTheAdminsOwnRole() {
        UUID adminId = userRepository.save(newUser("Alice")).getId();
        UUID bobId = userRepository.save(newUser("Bob")).getId();

        assertThat(adminService.setRoles(adminId, bobId, Set.of(Role.ADMIN)).getRoles()).containsExactly(Role.ADMIN);
        flush();
        assertThat(adminService.setRoles(adminId, bobId, Set.of()).getRoles()).isEmpty();
        flush();

        assertThatThrownBy(() -> adminService.setRoles(adminId, adminId, Set.of()))
                .isInstanceOf(RoleConflictException.class);
        assertThatThrownBy(() -> adminService.setRoles(adminId, UUID.randomUUID(), Set.of()))
                .isInstanceOf(UserNotFoundException.class);
        assertThat(adminService.listUsers()).extracting(UserModel::getEmail)
                .containsExactly("alice@example.com", "bob@example.com");
    }

    @Test
    void moveHouseBroker_switchesTheHouseOnceEveryDeviceIsMovedOrRemoved() {
        UUID mainId = brokerRepository.save(newBroker("main", "broker.example.com", "shared")).getId();
        UUID ownId = brokerRepository.save(newBroker("greenwood", "BROKER.example.com", "greenwood")).getId();
        UUID aliceId = userRepository.save(newUser("Alice")).getId();
        UUID charlieId = userRepository.save(newUser("Charlie")).getId();
        HouseModel house = homeQService.createHouse(aliceId, "Greenwood Manor");
        UUID garageId = UuidCreator.getTimeOrderedEpoch();
        UUID lightId = UuidCreator.getTimeOrderedEpoch();
        UUID porchId = UuidCreator.getTimeOrderedEpoch();
        homeQService.addDevice(aliceId, house.getId(), garageId, "Garage", DeviceTypeEnum.GARAGE_DOOR, null,
                DeviceSetupStatusEnum.ACTIVE, "a".repeat(64), garageId, 0, null);
        homeQService.addDevice(aliceId, house.getId(), lightId, "Garage light", DeviceTypeEnum.LIGHT, null,
                DeviceSetupStatusEnum.ACTIVE, "a".repeat(64), garageId, 1, null);
        homeQService.addDevice(aliceId, house.getId(), porchId, "Porch", DeviceTypeEnum.LIGHT, null,
                DeviceSetupStatusEnum.ACTIVE, "b".repeat(64), null, null, null);
        homeQService.addResident(aliceId, house.getId(), "charlie@example.com");
        flush();

        HouseModel moving = adminService.moveHouseBroker(house.getId(), ownId);
        flush();

        assertThat(moving.getPendingBroker()).get().extracting(BrokerModel::getId).isEqualTo(ownId);
        assertThat(moving.getBroker()).isEmpty();
        assertThat(moving.getDevices()).allMatch(DeviceModel::isBrokerChangePending);
        assertThatThrownBy(() -> adminService.moveHouseBroker(house.getId(), mainId))
                .isInstanceOf(BrokerMoveConflictException.class);
        assertThatThrownBy(() -> homeQService.commitDeviceBroker(charlieId, house.getId(), garageId, mainId))
                .isInstanceOf(BrokerMoveConflictException.class);

        homeQService.commitDeviceBroker(charlieId, house.getId(), lightId, ownId);
        flush();
        HouseModel halfway = adminService.getHouse(house.getId());
        assertThat(halfway.getPendingBroker()).isPresent();
        assertThat(halfway.getDevices()).filteredOn(DeviceModel::isBrokerChangePending)
                .extracting(DeviceModel::getId).containsExactly(porchId);

        adminService.removeDevice(house.getId(), porchId);
        flush();

        HouseModel moved = homeQService.getHousesForMember(charlieId).getFirst();
        assertThat(moved.getBroker()).get().extracting(BrokerModel::getUsername).isEqualTo("greenwood");
        assertThat(moved.getPendingBroker()).isEmpty();
        assertThat(moved.getDevices()).extracting(DeviceModel::getId).containsExactlyInAnyOrder(garageId, lightId);
        assertThat(homeQService.commitDeviceBroker(aliceId, house.getId(), garageId, ownId).getId()).isEqualTo(garageId);
        assertThatThrownBy(() -> adminService.moveHouseBroker(house.getId(), ownId))
                .isInstanceOf(BrokerMoveConflictException.class);
    }

    @Test
    void moveHouseBroker_refusesTheBrokerInUseAndOtherServers_andFlagsDevicesAddedMidMove() {
        UUID mainId = brokerRepository.save(newBroker("main", "broker.example.com", "shared")).getId();
        UUID otherId = brokerRepository.save(newBroker("other", "elsewhere.example.com", "x")).getId();
        UUID ownId = brokerRepository.save(newBroker("greenwood", "broker.example.com", "greenwood")).getId();
        UUID aliceId = userRepository.save(newUser("Alice")).getId();
        HouseModel house = homeQService.createHouse(aliceId, "Greenwood Manor");
        homeQService.addDevice(aliceId, house.getId(), null, "Garage", DeviceTypeEnum.GARAGE_DOOR, null,
                DeviceSetupStatusEnum.ACTIVE, "a".repeat(64), null, null, null);
        flush();

        assertThatThrownBy(() -> adminService.moveHouseBroker(house.getId(), mainId))
                .isInstanceOf(BrokerMoveConflictException.class);
        assertThatThrownBy(() -> adminService.moveHouseBroker(house.getId(), otherId))
                .isInstanceOf(BrokerMoveConflictException.class);
        assertThatThrownBy(() -> adminService.moveHouseBroker(house.getId(), UUID.randomUUID()))
                .isInstanceOf(BrokerNotFoundException.class);
        adminService.moveHouseBroker(house.getId(), ownId);
        flush();

        DeviceModel added = homeQService.addDevice(aliceId, house.getId(), null, "Porch", DeviceTypeEnum.LIGHT, null,
                DeviceSetupStatusEnum.ACTIVE, "b".repeat(64), null, null, null);

        assertThat(added.isBrokerChangePending()).isTrue();
        assertThat(adminService.listBrokers()).extracting(BrokerModel::getName)
                .containsExactly("greenwood", "main", "other");
    }

    @Test
    void moveHouseBroker_withNoDevices_switchesStraightAway() {
        brokerRepository.save(newBroker("main", "broker.example.com", "shared"));
        UUID ownId = adminService.createBroker(" greenwood ", " broker.example.com ", "greenwood", "pw", true).getId();
        UUID aliceId = userRepository.save(newUser("Alice")).getId();
        HouseModel house = homeQService.createHouse(aliceId, "Greenwood Manor");
        flush();

        HouseModel moved = adminService.moveHouseBroker(house.getId(), ownId);

        assertThat(moved.getBroker()).get().extracting(BrokerModel::getId).isEqualTo(ownId);
        assertThat(moved.getPendingBroker()).isEmpty();
    }

    @Test
    void setHomeAssistant_marksHomeqBoardsUntilAMembersAppSwitchesEachBoard() {
        UUID aliceId = userRepository.save(newUser("Alice")).getId();
        UUID charlieId = userRepository.save(newUser("Charlie")).getId();
        HouseModel house = homeQService.createHouse(aliceId, "Greenwood Manor");
        UUID garageId = UuidCreator.getTimeOrderedEpoch();
        UUID lightId = UuidCreator.getTimeOrderedEpoch();
        UUID porchId = UuidCreator.getTimeOrderedEpoch();
        UUID shellyId = UuidCreator.getTimeOrderedEpoch();
        homeQService.addDevice(aliceId, house.getId(), garageId, "Garage", DeviceTypeEnum.GARAGE_DOOR, null,
                DeviceSetupStatusEnum.ACTIVE, "a".repeat(64), garageId, 0, null);
        homeQService.addDevice(aliceId, house.getId(), lightId, "Garage light", DeviceTypeEnum.LIGHT, null,
                DeviceSetupStatusEnum.ACTIVE, "a".repeat(64), garageId, 1, null);
        homeQService.addDevice(aliceId, house.getId(), porchId, "Porch", DeviceTypeEnum.LIGHT, null,
                DeviceSetupStatusEnum.ACTIVE, "b".repeat(64), null, null, null);
        homeQService.addDevice(aliceId, house.getId(), shellyId, "Kitchen", DeviceTypeEnum.LIGHT, null,
                DeviceSetupStatusEnum.ACTIVE, "c".repeat(64), null, 0, HomeQService.SHELLY_BOARD_PREFIX + "abc");
        homeQService.addResident(aliceId, house.getId(), "charlie@example.com");
        flush();

        assertThat(house.isHomeAssistantAllowed()).isTrue();
        HouseModel off = adminService.setHomeAssistant(house.getId(), false);
        flush();

        assertThat(off.isHomeAssistantAllowed()).isFalse();
        assertThat(off.getDevices()).filteredOn(DeviceModel::isHomeAssistantChangePending)
                .extracting(DeviceModel::getId).containsExactlyInAnyOrder(garageId, lightId, porchId);
        assertThatThrownBy(() -> homeQService.commitDeviceHomeAssistant(charlieId, house.getId(), lightId, true))
                .isInstanceOf(HomeAssistantConflictException.class);

        homeQService.commitDeviceHomeAssistant(charlieId, house.getId(), lightId, false);
        flush();
        adminService.setHomeAssistant(house.getId(), false);
        flush();

        HouseModel halfway = homeQService.getHousesForMember(charlieId).getFirst();
        assertThat(halfway.isHomeAssistantAllowed()).isFalse();
        assertThat(halfway.getDevices()).filteredOn(DeviceModel::isHomeAssistantChangePending)
                .extracting(DeviceModel::getId).containsExactly(porchId);
        assertThat(homeQService.commitDeviceHomeAssistant(aliceId, house.getId(), garageId, false).getId())
                .isEqualTo(garageId);

        DeviceModel added = homeQService.addDevice(aliceId, house.getId(), null, "Gate", DeviceTypeEnum.GARAGE_DOOR,
                null, DeviceSetupStatusEnum.ACTIVE, "d".repeat(64), null, null, null);
        assertThat(added.isHomeAssistantChangePending()).isTrue();
        flush();

        HouseModel on = adminService.setHomeAssistant(house.getId(), true);

        assertThat(on.isHomeAssistantAllowed()).isTrue();
        assertThat(on.getDevices()).filteredOn(DeviceModel::isHomeAssistantChangePending)
                .extracting(DeviceModel::getId).containsExactlyInAnyOrder(garageId, lightId, porchId, added.getId());
        assertThatThrownBy(() -> adminService.setHomeAssistant(UUID.randomUUID(), false))
                .isInstanceOf(HouseNotFoundException.class);
    }

    @Test
    void adminUsers_findAUserWithTheirHousesAndRoles_fixTheirDetailsAndDisableThem() {
        UUID adminId = userRepository.save(newUser("Admin")).getId();
        UUID aliceId = userRepository.save(newUser("Alice")).getId();
        userRepository.save(newUser("Charlie"));
        HouseModel greenwood = homeQService.createHouse(aliceId, "Greenwood Manor");
        UUID charlieId = homeQService.createHouse(
                userRepository.findByTypedEmail("charlie@example.com").orElseThrow().getId(), "Beach House")
                .getOwners().getFirst().getId();
        HouseModel beach = homeQService.getHousesForMember(charlieId).getFirst();
        homeQService.addResident(charlieId, beach.getId(), "alice@example.com");
        flush();

        UserModel alice = adminUserService.findByEmail(" Alice@Example.com ");
        List<HouseModel> houses = adminUserService.housesOf(alice.getId());

        assertThat(alice.getId()).isEqualTo(aliceId);
        assertThat(houses).extracting(HouseModel::getName).containsExactly("Beach House", "Greenwood Manor");
        assertThat(houses.getFirst().getOwners()).extracting(UserModel::getId).containsExactly(charlieId);
        assertThat(houses.get(1).getId()).isEqualTo(greenwood.getId());
        assertThatThrownBy(() -> adminUserService.findByEmail("nobody@example.com"))
                .isInstanceOf(UserNotFoundException.class);

        UserModel updated = adminUserService.updateUser(aliceId, " Alicia ", "Jones", " ");
        flush();
        assertThat(updated.getName()).isEqualTo("Alicia");
        assertThat(updated.getCell()).isEmpty();

        UserModel disabled = adminUserService.setDisabled(adminId, aliceId, true);
        flush();
        assertThat(disabled.getDisabledAt()).isPresent();
        verify(refreshTokenService).revokeAll(aliceId);
        assertThatThrownBy(() -> adminUserService.setDisabled(adminId, adminId, true))
                .isInstanceOf(RoleConflictException.class);
        assertThat(adminUserService.setDisabled(adminId, aliceId, false).getDisabledAt()).isEmpty();
    }

    @Test
    void adminHouses_createRenameAddResidentsAndEditDevices() {
        UUID aliceId = userRepository.save(newUser("Alice")).getId();
        userRepository.save(newUser("Charlie"));

        HouseModel house = adminService.createHouse(" Greenwood Manor ", "alice@example.com");
        flush();
        UUID gateId = UuidCreator.getTimeOrderedEpoch();
        homeQService.addDevice(aliceId, house.getId(), gateId, "Gate", DeviceTypeEnum.GARAGE_DOOR, null,
                DeviceSetupStatusEnum.ACTIVE, "a".repeat(64), null, null, null);
        flush();

        assertThat(house.getName()).isEqualTo("Greenwood Manor");
        assertThat(house.getOwners()).extracting(UserModel::getId).containsExactly(aliceId);
        assertThat(adminService.renameHouse(house.getId(), "Greenwood").getName()).isEqualTo("Greenwood");
        assertThat(adminService.addResident(house.getId(), "charlie@example.com").getResidents())
                .extracting(UserModel::getName).containsExactly("Charlie");
        assertThatThrownBy(() -> adminService.addResident(house.getId(), "alice@example.com"))
                .isInstanceOf(HouseMemberConflictException.class);
        DeviceModel gate = adminService.updateDevice(house.getId(), gateId, " Front gate ", false, null);
        assertThat(gate.getName()).isEqualTo("Front gate");
        assertThat(gate.notifiesStatus()).isFalse();
        assertThat(gate.getType()).isEqualTo(DeviceTypeEnum.GARAGE_DOOR);
        assertThatThrownBy(() -> adminService.createHouse("Nowhere", "nobody@example.com"))
                .isInstanceOf(UserNotFoundException.class);
    }

    @Test
    void paymentNotice_isPushedToOwnersAndShownOnlyToThemUntilCleared() {
        UUID aliceId = userRepository.save(newUser("Alice")).getId();
        UUID charlieId = userRepository.save(newUser("Charlie")).getId();
        HouseModel house = homeQService.createHouse(aliceId, "Greenwood Manor");
        homeQService.addResident(aliceId, house.getId(), "charlie@example.com");
        flush();

        HouseModel sent = paymentNoticeService.send(house.getId(), " ");
        flush();

        assertThat(sent.getPaymentNoticeMessage()).contains(PaymentNoticeService.DEFAULT_MESSAGE);
        assertThat(sent.getPaymentNoticeAt()).isPresent();
        ArgumentCaptor<PushMessageModel> push = ArgumentCaptor.forClass(PushMessageModel.class);
        verify(firebaseService).sendMessage(eq(List.of(aliceId.toString())), push.capture());
        assertThat(push.getValue().getNotification().getTitle()).isEqualTo(PaymentNoticeService.TITLE);
        assertThat(push.getValue().getNotification().getBody()).isEqualTo(PaymentNoticeService.DEFAULT_MESSAGE);
        assertThat(homeQService.getHousesForMember(aliceId).getFirst().getPaymentNoticeMessage()).isPresent();
        assertThat(homeQService.getHousesForMember(charlieId).getFirst().getPaymentNoticeMessage()).isEmpty();

        doThrow(new RuntimeException("Firebase is down")).when(firebaseService).sendMessage(anyList(), any());
        HouseModel resent = paymentNoticeService.send(house.getId(), "Pay by Friday to keep remote control");
        flush();

        assertThat(resent.getPaymentNoticeMessage()).contains("Pay by Friday to keep remote control");
        assertThat(paymentNoticeService.clear(house.getId()).getPaymentNoticeMessage()).isEmpty();
        flush();
        assertThat(homeQService.getHousesForMember(aliceId).getFirst().getPaymentNoticeAt()).isEmpty();
        assertThatThrownBy(() -> paymentNoticeService.send(UUID.randomUUID(), null))
                .isInstanceOf(HouseNotFoundException.class);
    }

    @Test
    void suspendHouse_hidesSecretsAndRefusesChangesUntilResumed_butMembersCanStillLeave() {
        UUID aliceId = userRepository.save(newUser("Alice")).getId();
        UUID charlieId = userRepository.save(newUser("Charlie")).getId();
        userRepository.save(newUser("Dana"));
        HouseModel house = homeQService.createHouse(aliceId, "Greenwood Manor");
        UUID garageId = UuidCreator.getTimeOrderedEpoch();
        homeQService.addDevice(aliceId, house.getId(), garageId, "Garage", DeviceTypeEnum.GARAGE_DOOR, null,
                DeviceSetupStatusEnum.ACTIVE, "a".repeat(64), null, null, null);
        homeQService.addResident(aliceId, house.getId(), "charlie@example.com");
        flush();

        HouseModel suspended = adminService.suspendHouse(house.getId(), " Unpaid since November ");
        flush();

        assertThat(suspended.isSuspended()).isTrue();
        assertThat(suspended.getSuspensionMessage()).contains("Unpaid since November");
        HouseModel seen = homeQService.getHousesForMember(aliceId).getFirst();
        assertThat(seen.isSuspended()).isTrue();
        assertThat(seen.getDevices()).singleElement().satisfies(device -> {
            assertThat(device.getSecret()).isEmpty();
            assertThat(device.getPendingSecret()).isEmpty();
        });
        assertThat(seen.getBroker()).isEmpty();
        assertThatThrownBy(() -> homeQService.addDevice(aliceId, house.getId(), null, "Porch", DeviceTypeEnum.LIGHT,
                null, DeviceSetupStatusEnum.ACTIVE, "b".repeat(64), null, null, null))
                .isInstanceOf(HouseSuspendedException.class)
                .hasMessage("Unpaid since November");
        assertThatThrownBy(() -> homeQService.addResident(aliceId, house.getId(), "dana@example.com"))
                .isInstanceOf(HouseSuspendedException.class);
        assertThatThrownBy(() -> homeQService.commitDeviceSecret(charlieId, house.getId(), garageId, "a".repeat(64)))
                .isInstanceOf(HouseSuspendedException.class);

        homeQService.leaveHouse(charlieId, house.getId());
        adminService.suspendHouse(house.getId(), null);
        flush();
        HouseModel resumed = adminService.resumeHouse(house.getId());
        flush();

        assertThat(resumed.isSuspended()).isFalse();
        assertThat(resumed.getSuspensionMessage()).isEmpty();
        assertThat(resumed.getResidents()).isEmpty();
        assertThat(homeQService.getHousesForMember(aliceId).getFirst().getDevices())
                .singleElement().satisfies(device -> assertThat(device.getSecret()).isPresent());
        assertThat(homeQService.addResident(aliceId, house.getId(), "dana@example.com").getName()).isEqualTo("Dana");
    }

    @Test
    void setFeature_overridesTheDefaultForOneHouse_andStopsNewShellyDevicesWhenOff() {
        UUID aliceId = userRepository.save(newUser("Alice")).getId();
        HouseModel house = homeQService.createHouse(aliceId, "Greenwood Manor");
        HouseModel other = homeQService.createHouse(aliceId, "Beach House");
        UUID kitchenId = UuidCreator.getTimeOrderedEpoch();
        homeQService.addDevice(aliceId, house.getId(), kitchenId, "Kitchen", DeviceTypeEnum.LIGHT, null,
                DeviceSetupStatusEnum.ACTIVE, "c".repeat(64), null, 0, HomeQService.SHELLY_BOARD_PREFIX + "abc");
        flush();

        HouseModel off = adminService.setFeature(house.getId(), HouseFeatureEnum.SHELLY, false);
        flush();

        assertThat(off.isEnabled(HouseFeatureEnum.SHELLY)).isFalse();
        assertThat(off.isEnabled(HouseFeatureEnum.BLUETOOTH_SETUP)).isTrue();
        assertThat(off.getFeatureOverrides()).containsOnlyKeys(HouseFeatureEnum.SHELLY);
        assertThat(adminService.getHouse(other.getId()).isEnabled(HouseFeatureEnum.SHELLY)).isTrue();
        assertThatThrownBy(() -> homeQService.addDevice(aliceId, house.getId(), null, "Pantry", DeviceTypeEnum.LIGHT,
                null, DeviceSetupStatusEnum.ACTIVE, "d".repeat(64), null, 0, HomeQService.SHELLY_BOARD_PREFIX + "def"))
                .isInstanceOf(FeatureDisabledException.class);
        assertThat(homeQService.updateDevice(aliceId, house.getId(), kitchenId, "Kitchen light", DeviceTypeEnum.LIGHT,
                DeviceSetupStatusEnum.ACTIVE).getName()).isEqualTo("Kitchen light");

        HouseModel reset = adminService.setFeature(house.getId(), HouseFeatureEnum.SHELLY, null);
        flush();

        assertThat(reset.getFeatureOverrides()).isEmpty();
        assertThat(adminService.getHouse(house.getId()).isEnabled(HouseFeatureEnum.SHELLY)).isTrue();
    }

    @Test
    void limits_countBoardsAndResidents_andAdminsCanRaiseThemForOneHouse() {
        UUID aliceId = userRepository.save(newUser("Alice")).getId();
        userRepository.save(newUser("Charlie"));
        userRepository.save(newUser("Dana"));
        HouseModel house = homeQService.createHouse(aliceId, "Greenwood Manor");
        UUID garageId = UuidCreator.getTimeOrderedEpoch();
        UUID lightId = UuidCreator.getTimeOrderedEpoch();
        homeQService.addDevice(aliceId, house.getId(), garageId, "Garage", DeviceTypeEnum.GARAGE_DOOR, null,
                DeviceSetupStatusEnum.ACTIVE, "a".repeat(64), garageId, 0, null);
        homeQService.addDevice(aliceId, house.getId(), null, "Porch", DeviceTypeEnum.LIGHT, null,
                DeviceSetupStatusEnum.ACTIVE, "b".repeat(64), null, null, null);
        homeQService.addDevice(aliceId, house.getId(), lightId, "Garage light", DeviceTypeEnum.LIGHT, null,
                DeviceSetupStatusEnum.ACTIVE, "a".repeat(64), garageId, 1, null);
        homeQService.addResident(aliceId, house.getId(), "charlie@example.com");
        adminService.setLimits(house.getId(), 2, 1);
        flush();

        assertThatThrownBy(() -> homeQService.addDevice(aliceId, house.getId(), null, "Gate",
                DeviceTypeEnum.GARAGE_DOOR, null, DeviceSetupStatusEnum.ACTIVE, "c".repeat(64), null, null, null))
                .isInstanceOf(HouseLimitException.class);
        assertThatThrownBy(() -> homeQService.addResident(aliceId, house.getId(), "dana@example.com"))
                .isInstanceOf(HouseLimitException.class);
        assertThat(limits.maxDevices(adminService.getHouse(house.getId()))).isEqualTo(2);

        HouseModel raised = adminService.setLimits(house.getId(), 3, 2);
        flush();
        homeQService.addDevice(aliceId, house.getId(), null, "Gate", DeviceTypeEnum.GARAGE_DOOR, null,
                DeviceSetupStatusEnum.ACTIVE, "c".repeat(64), null, null, null);
        homeQService.addResident(aliceId, house.getId(), "dana@example.com");
        flush();

        assertThat(limits.maxDevices(raised)).isEqualTo(3);
        assertThat(limits.maxResidents(raised)).isEqualTo(2);
        assertThat(adminService.getHouse(house.getId()).getDevices()).hasSize(4);
        assertThat(limits.maxResidents(adminService.setLimits(house.getId(), null, null))).isEqualTo(10);
    }

    @Test
    void announcement_isReplacedWithANewIdAndCanBeCleared() {
        assertThat(announcementService.current()).isEmpty();

        AnnouncementModel first = announcementService.set(" Remote control is down until 18:00 ");
        AnnouncementModel second = announcementService.set("Back to normal");
        flush();

        assertThat(first.getMessage()).isEqualTo("Remote control is down until 18:00");
        assertThat(second.getId()).isNotEqualTo(first.getId());
        assertThat(announcementService.current()).get().extracting(AnnouncementModel::getMessage)
                .isEqualTo("Back to normal");

        announcementService.clear();

        assertThat(announcementService.current()).isEmpty();
    }

    private BrokerEntity newBroker(String name, String server, String username) {
        BrokerEntity broker = new BrokerEntity();
        broker.setName(name);
        broker.setServer(server);
        broker.setUsername(username);
        broker.setPassword("secret-" + username);
        broker.setSecure(true);
        return broker;
    }

    private void flush() {
        entityManager.flush();
        entityManager.clear();
    }

    private UserEntity newUser(String name) {
        UserEntity user = new UserEntity();
        user.setName(name);
        user.setSurname("Smith");
        user.setEmail(name.toLowerCase() + "@example.com");
        return user;
    }
}
