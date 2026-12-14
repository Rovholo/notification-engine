package com.bitkulcha.notification_engine.service;

import com.bitkulcha.notification_engine.domain.enums.DeviceSetupStatusEnum;
import com.bitkulcha.notification_engine.domain.enums.DeviceTypeEnum;
import com.bitkulcha.notification_engine.domain.model.BrokerModel;
import com.bitkulcha.notification_engine.domain.model.DeviceModel;
import com.bitkulcha.notification_engine.domain.model.HouseModel;
import com.bitkulcha.notification_engine.domain.model.Role;
import com.bitkulcha.notification_engine.domain.model.UserModel;
import com.bitkulcha.notification_engine.exception.BrokerMoveConflictException;
import com.bitkulcha.notification_engine.exception.BrokerNotFoundException;
import com.bitkulcha.notification_engine.exception.HouseMemberConflictException;
import com.bitkulcha.notification_engine.exception.HouseNotFoundException;
import com.bitkulcha.notification_engine.exception.RoleConflictException;
import com.bitkulcha.notification_engine.exception.UserNotFoundException;
import com.bitkulcha.notification_engine.repository.BrokerRepository;
import com.bitkulcha.notification_engine.repository.UserRepository;
import com.bitkulcha.notification_engine.repository.entity.BrokerEntity;
import com.bitkulcha.notification_engine.repository.entity.UserEntity;
import com.github.f4b6a3.uuid.UuidCreator;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:homeq-admin-test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "mqtt.broker-name=main"
})
@Import({AdminService.class, HomeQService.class, DeviceSecretRotation.class, HouseBrokerMove.class, BrokerService.class})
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
