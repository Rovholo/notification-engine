package com.bitkulcha.notification_engine.service;

import com.bitkulcha.notification_engine.domain.enums.DeviceSetupStatusEnum;
import com.bitkulcha.notification_engine.domain.enums.DeviceTypeEnum;
import com.bitkulcha.notification_engine.domain.enums.HouseFeatureEnum;
import com.bitkulcha.notification_engine.domain.enums.InstallationStatusEnum;
import com.bitkulcha.notification_engine.domain.enums.MessageChannelEnum;
import com.bitkulcha.notification_engine.domain.enums.MessageTargetEnum;
import com.bitkulcha.notification_engine.domain.model.AddressModel;
import com.bitkulcha.notification_engine.domain.model.AddressModelImmtbl;
import com.bitkulcha.notification_engine.domain.model.AdminMessageModel;
import com.bitkulcha.notification_engine.domain.model.AnnouncementModel;
import com.bitkulcha.notification_engine.domain.model.BrokerModel;
import com.bitkulcha.notification_engine.domain.model.DeviceModel;
import com.bitkulcha.notification_engine.domain.model.EmailMessageModel;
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
import com.bitkulcha.notification_engine.exception.HouseNotFoundException;
import com.bitkulcha.notification_engine.exception.HouseSuspendedException;
import com.bitkulcha.notification_engine.exception.MessageConflictException;
import com.bitkulcha.notification_engine.exception.RoleConflictException;
import com.bitkulcha.notification_engine.exception.SuperUserRequiredException;
import com.bitkulcha.notification_engine.exception.UserNotFoundException;
import com.bitkulcha.notification_engine.repository.BrokerRepository;
import com.bitkulcha.notification_engine.repository.HouseRepository;
import com.bitkulcha.notification_engine.repository.UserRepository;
import com.bitkulcha.notification_engine.repository.entity.BrokerEntity;
import com.bitkulcha.notification_engine.repository.entity.HouseEntity;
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
import org.springframework.mail.MailSendException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.bitkulcha.notification_engine.HouseFixtures.ADDRESS;
import static com.bitkulcha.notification_engine.HouseFixtures.CONTACT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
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
        "homeq.limits.max-residents=10",
        "homeq.installations-email=installs@example.com"
})
@Import({AdminService.class, HomeQService.class, DeviceSecretRotation.class, HouseBrokerMove.class,
        HouseHomeAssistantSwitch.class, HouseCreator.class, HouseLimits.class, AnnouncementService.class,
        BrokerService.class, InstallationNotifier.class, SuperUserCheck.class, AdminMessageService.class,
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

    @MockitoBean
    private EmailService emailService;

    @Autowired
    private InstallationNotifier installationNotifier;

    @Autowired
    private AdminMessageService messageService;

    @Autowired
    private AdminUserService adminUserService;

    @Autowired
    private HouseLimits limits;

    @Autowired
    private HouseRepository houseRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void addOwner_movesAResidentToOwnerAndRejectsExistingOwners() {
        UUID aliceId = userRepository.save(newUser("Alice")).getId();
        UUID charlieId = userRepository.save(newUser("Charlie")).getId();
        HouseModel house = homeQService.createHouse(aliceId, "Greenwood Manor", ADDRESS, CONTACT);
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
        HouseModel house = homeQService.createHouse(aliceId, "Greenwood Manor", ADDRESS, CONTACT);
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
        HouseModel house = homeQService.createHouse(aliceId, "Greenwood Manor", ADDRESS, CONTACT);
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
        HouseModel house = homeQService.createHouse(aliceId, "Greenwood Manor", ADDRESS, CONTACT);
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
    void setRoles_onlySuperUsersCanMakeOrUnmakeAdmins_andNeverDropTheirOwnSuperUserRole() {
        UUID superId = userRepository.save(newUser("Alice", Role.SUPER_USER)).getId();
        UUID adminId = userRepository.save(newUser("Bob", Role.ADMIN)).getId();
        UUID carolId = userRepository.save(newUser("Carol")).getId();
        flush();

        assertThat(adminService.setRoles(superId, carolId, Set.of(Role.ADMIN)).getRoles()).containsExactly(Role.ADMIN);
        flush();
        assertThat(userRepository.findById(carolId).orElseThrow().getUpdatedBy()).isNull();
        assertThat(adminService.setRoles(superId, carolId, Set.of()).getRoles()).isEmpty();
        assertThat(adminService.setRoles(superId, adminId, Set.of(Role.SUPER_USER)).getRoles())
                .containsExactly(Role.SUPER_USER);
        flush();

        assertThatThrownBy(() -> adminService.setRoles(carolId, carolId, Set.of(Role.ADMIN)))
                .isInstanceOf(SuperUserRequiredException.class);
        assertThatThrownBy(() -> adminService.setRoles(superId, superId, Set.of(Role.ADMIN)))
                .isInstanceOf(RoleConflictException.class);
        assertThatThrownBy(() -> adminService.setRoles(superId, UUID.randomUUID(), Set.of()))
                .isInstanceOf(UserNotFoundException.class);
        assertThat(adminService.listUsers()).extracting(UserModel::getEmail)
                .containsExactly("alice@example.com", "bob@example.com", "carol@example.com");
    }

    @Test
    void newHouses_needAContactNumber_waitForInstallation_andTellTheOwnersAndTheTeam() {
        UUID aliceId = userRepository.save(newUser("Alice")).getId();
        UserEntity bob = newUser("Bob");
        bob.setCell("083 111 2222");
        userRepository.save(bob);
        userRepository.save(newUser("Charlie"));
        flush();

        HouseModel greenwood = homeQService.createHouse(aliceId, "Greenwood Manor", ADDRESS, " 082 555 1234 ");
        HouseModel beach = adminService.createHouse("Beach House", "bob@example.com", ADDRESS, null);
        homeQService.addResident(aliceId, greenwood.getId(), "charlie@example.com");
        flush();

        assertThat(greenwood.getInstallationStatus()).isEqualTo(InstallationStatusEnum.REQUESTED);
        assertThat(greenwood.getAddress()).contains(ADDRESS);
        assertThat(greenwood.getContactNumber()).contains("082 555 1234");
        assertThat(userRepository.findById(aliceId).orElseThrow().getCell()).isEqualTo("082 555 1234");
        assertThat(beach.getContactNumber()).contains("083 111 2222");
        assertThat(homeQService.getHousesForMember(userRepository.findByTypedEmail("charlie@example.com")
                .orElseThrow().getId()).getFirst().getContactNumber()).isEmpty();
        assertThatThrownBy(() -> adminService.createHouse("Flat", "charlie@example.com", ADDRESS, null))
                .isInstanceOf(HouseMemberConflictException.class);

        installationNotifier.send(greenwood.getId());

        ArgumentCaptor<PushMessageModel> push = ArgumentCaptor.forClass(PushMessageModel.class);
        verify(firebaseService).sendMessage(eq(List.of(aliceId.toString())), push.capture());
        assertThat(push.getValue().getNotification().getBody())
                .contains("Greenwood Manor", "technician will contact you on 082 555 1234");
        ArgumentCaptor<EmailMessageModel> emails = ArgumentCaptor.forClass(EmailMessageModel.class);
        verify(emailService, times(2)).sendEmail(emails.capture());
        assertThat(emails.getAllValues()).extracting(EmailMessageModel::getTo)
                .containsExactly(List.of("alice@example.com"), List.of("installs@example.com"));
        assertThat(emails.getAllValues().get(1).getBody()).contains("12 Oak Street, Gardens, Cape Town 8001",
                "082 555 1234", "alice@example.com");
    }

    @Test
    void installations_listTheHousesWaiting_andOwnersCanFixTheirDetails() {
        UUID aliceId = userRepository.save(newUser("Alice")).getId();
        HouseModel greenwood = homeQService.createHouse(aliceId, "Greenwood Manor", ADDRESS, CONTACT);
        HouseModel beach = homeQService.createHouse(aliceId, "Beach House", ADDRESS, CONTACT);
        flush();

        HouseModel booked = adminService.setInstallation(beach.getId(), InstallationStatusEnum.SCHEDULED,
                LocalDate.of(2027, 1, 12), " Gate code 1234 ");
        adminService.setInstallation(greenwood.getId(), InstallationStatusEnum.INSTALLED, null, null);
        flush();

        assertThat(booked.getInstallationScheduledFor()).contains(LocalDate.of(2027, 1, 12));
        assertThat(booked.getInstallationNote()).contains("Gate code 1234");
        assertThat(adminService.installations(null)).extracting(HouseModel::getName).containsExactly("Beach House");
        assertThat(adminService.installations(InstallationStatusEnum.INSTALLED)).extracting(HouseModel::getName)
                .containsExactly("Greenwood Manor");

        AddressModel moved = AddressModelImmtbl.copyOf(ADDRESS).withLine1("14 Oak Street").withLine2("Unit 3");
        HouseModel updated = homeQService.updateHouse(aliceId, beach.getId(), "Beach Cottage", moved,
                "082 999 0000");
        assertThat(updated.getAddress()).get().extracting(AddressModel::lines).asList()
                .containsExactly("14 Oak Street", "Unit 3", "Gardens", "Cape Town 8001");
        assertThat(updated.getContactNumber()).contains("082 999 0000");
    }

    @Test
    void messages_goOnlyToRegisteredUsers_leaveOutDisabledOnes_andAreRecorded() {
        UUID adminId = userRepository.save(newUser("Admin", Role.ADMIN)).getId();
        UUID aliceId = userRepository.save(newUser("Alice")).getId();
        UserEntity charlie = newUser("Charlie");
        userRepository.save(charlie);
        UserEntity dana = newUser("Dana");
        dana.setDisabledAt(Instant.now());
        userRepository.save(dana);
        HouseModel house = homeQService.createHouse(aliceId, "Greenwood Manor", ADDRESS, CONTACT);
        homeQService.addResident(aliceId, house.getId(), "charlie@example.com");
        homeQService.addResident(aliceId, house.getId(), "dana@example.com");
        flush();

        AdminMessageModel push = messageService.send(adminId, MessageChannelEnum.PUSH, MessageTargetEnum.USER,
                " Alice@Example.com ", null, "Maintenance", "Remote control is down tonight", null);
        verify(firebaseService).sendMessage(eq(List.of(aliceId.toString())), any());
        assertThat(push.getRecipients()).isEqualTo(1);
        assertThat(push.getTargetUserId()).contains(aliceId);

        AdminMessageModel owners = messageService.send(adminId, MessageChannelEnum.EMAIL,
                MessageTargetEnum.HOUSE_OWNERS, null, house.getId(), "Your house", "Hello owners", null);
        AdminMessageModel members = messageService.send(adminId, MessageChannelEnum.EMAIL,
                MessageTargetEnum.HOUSE_MEMBERS, null, house.getId(), "Your house", "Hello everyone", null);
        ArgumentCaptor<EmailMessageModel> emails = ArgumentCaptor.forClass(EmailMessageModel.class);
        verify(emailService, times(3)).sendEmail(emails.capture());
        assertThat(emails.getAllValues()).extracting(EmailMessageModel::getTo).containsExactly(
                List.of("alice@example.com"), List.of("alice@example.com"), List.of("charlie@example.com"));
        assertThat(emails.getAllValues()).allSatisfy(email -> assertThat(email.getAttachments()).isEmpty());
        assertThat(owners.getRecipients()).isEqualTo(1);
        assertThat(members.getRecipients()).isEqualTo(2);

        doThrow(new MailSendException("down")).when(emailService).sendEmail(any());
        assertThat(messageService.send(adminId, MessageChannelEnum.EMAIL, MessageTargetEnum.USER,
                "charlie@example.com", null, "Hi", "Hello", null).getFailed()).isEqualTo(1);
        assertThatThrownBy(() -> messageService.send(adminId, MessageChannelEnum.PUSH, MessageTargetEnum.USER,
                "nobody@example.com", null, "Hi", "Hello", null)).isInstanceOf(UserNotFoundException.class);
        assertThatThrownBy(() -> messageService.send(adminId, MessageChannelEnum.PUSH,
                MessageTargetEnum.HOUSE_OWNERS, null, UUID.randomUUID(), "Hi", "Hello", null))
                .isInstanceOf(HouseNotFoundException.class);
        assertThatThrownBy(() -> messageService.send(adminId, MessageChannelEnum.PUSH, MessageTargetEnum.USER,
                "dana@example.com", null, "Hi", "Hello", null)).isInstanceOf(MessageConflictException.class);
        flush();

        assertThat(messageService.messages()).hasSize(4).first()
                .satisfies(latest -> assertThat(latest.getSentBy()).contains(adminId));
    }

    @Test
    void messages_toEveryone_needASuperUserAndTheRightCount() {
        UUID adminId = userRepository.save(newUser("Admin", Role.ADMIN)).getId();
        UUID superId = userRepository.save(newUser("Super", Role.SUPER_USER)).getId();
        userRepository.save(newUser("Alice"));
        flush();

        assertThatThrownBy(() -> messageService.send(adminId, MessageChannelEnum.PUSH, MessageTargetEnum.EVERYONE,
                null, null, "Hi", "Hello", 3)).isInstanceOf(SuperUserRequiredException.class);
        assertThatThrownBy(() -> messageService.send(superId, MessageChannelEnum.PUSH, MessageTargetEnum.EVERYONE,
                null, null, "Hi", "Hello", null))
                .isInstanceOf(MessageConflictException.class)
                .hasMessageContaining("would reach 3 people");
        assertThatThrownBy(() -> messageService.send(superId, MessageChannelEnum.PUSH, MessageTargetEnum.EVERYONE,
                null, null, "Hi", "Hello", 2)).isInstanceOf(MessageConflictException.class);

        assertThat(messageService.send(superId, MessageChannelEnum.PUSH, MessageTargetEnum.EVERYONE, null, null,
                "Hi", "Hello", 3).getRecipients()).isEqualTo(3);
    }

    @Test
    void superUserBootstrap_makesTheFirstSuperUserOnlyWhileThereIsNone() {
        UUID aliceId = userRepository.save(newUser("Alice")).getId();
        UUID bobId = userRepository.save(newUser("Bob")).getId();
        flush();

        new SuperUserBootstrap(userRepository, " Alice@Example.com ").run(null);
        new SuperUserBootstrap(userRepository, "bob@example.com").run(null);
        flush();

        assertThat(userRepository.findById(aliceId).orElseThrow().getRoles()).containsExactly(Role.SUPER_USER);
        assertThat(userRepository.findById(bobId).orElseThrow().getRoles()).isEmpty();
    }

    @Test
    void adminChanges_recordTheAdmin_andMembershipChangesMarkTheHouse() throws InterruptedException {
        UUID adminId = userRepository.save(newUser("Admin", Role.ADMIN)).getId();
        UUID aliceId = userRepository.save(newUser("Alice")).getId();
        userRepository.save(newUser("Charlie"));
        HouseModel house = homeQService.createHouse(aliceId, "Greenwood Manor", ADDRESS, CONTACT);
        flush();
        Instant created = houseRepository.findById(house.getId()).orElseThrow().getUpdatedAt();
        Thread.sleep(5);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(adminId, null, List.of()));
        try {
            adminService.addResident(house.getId(), "charlie@example.com");
            flush();
        } finally {
            SecurityContextHolder.clearContext();
        }

        HouseEntity changed = houseRepository.findById(house.getId()).orElseThrow();
        assertThat(changed.getUpdatedBy()).isEqualTo(adminId);
        assertThat(changed.getUpdatedAt()).isAfter(created);
        assertThat(adminService.getHouse(house.getId()).getUpdatedBy()).contains(adminId);
    }

    @Test
    void admins_canOnlyChangeOrdinaryAccounts_superUsersCanChangeAdminsToo() {
        UUID superId = userRepository.save(newUser("Alice", Role.SUPER_USER)).getId();
        UUID adminId = userRepository.save(newUser("Bob", Role.ADMIN)).getId();
        UUID otherAdminId = userRepository.save(newUser("Dan", Role.ADMIN)).getId();
        UUID carolId = userRepository.save(newUser("Carol")).getId();
        flush();

        assertThat(adminUserService.setDisabled(adminId, carolId, true).getDisabledAt()).isPresent();
        assertThat(adminUserService.updateUser(adminId, adminId, "Robert", "Smith", null).getName())
                .isEqualTo("Robert");
        assertThatThrownBy(() -> adminUserService.setDisabled(adminId, otherAdminId, true))
                .isInstanceOf(SuperUserRequiredException.class);
        assertThatThrownBy(() -> adminUserService.setDisabled(adminId, superId, true))
                .isInstanceOf(SuperUserRequiredException.class);
        assertThatThrownBy(() -> adminUserService.updateUser(adminId, otherAdminId, "Daniel", "Smith", null))
                .isInstanceOf(SuperUserRequiredException.class);
        assertThat(adminUserService.setDisabled(superId, otherAdminId, true).getDisabledAt()).isPresent();
        assertThat(adminUserService.updateUser(superId, adminId, "Bob", "Jones", null).getSurname())
                .isEqualTo("Jones");
    }

    @Test
    void moveHouseBroker_switchesTheHouseOnceEveryDeviceIsMovedOrRemoved() {
        UUID mainId = brokerRepository.save(newBroker("main", "broker.example.com", "shared")).getId();
        UUID ownId = brokerRepository.save(newBroker("greenwood", "BROKER.example.com", "greenwood")).getId();
        UUID aliceId = userRepository.save(newUser("Alice")).getId();
        UUID charlieId = userRepository.save(newUser("Charlie")).getId();
        HouseModel house = homeQService.createHouse(aliceId, "Greenwood Manor", ADDRESS, CONTACT);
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
        HouseModel house = homeQService.createHouse(aliceId, "Greenwood Manor", ADDRESS, CONTACT);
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
        HouseModel house = homeQService.createHouse(aliceId, "Greenwood Manor", ADDRESS, CONTACT);
        flush();

        HouseModel moved = adminService.moveHouseBroker(house.getId(), ownId);

        assertThat(moved.getBroker()).get().extracting(BrokerModel::getId).isEqualTo(ownId);
        assertThat(moved.getPendingBroker()).isEmpty();
    }

    @Test
    void setHomeAssistant_marksHomeqBoardsUntilAMembersAppSwitchesEachBoard() {
        UUID aliceId = userRepository.save(newUser("Alice")).getId();
        UUID charlieId = userRepository.save(newUser("Charlie")).getId();
        HouseModel house = homeQService.createHouse(aliceId, "Greenwood Manor", ADDRESS, CONTACT);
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
        HouseModel greenwood = homeQService.createHouse(aliceId, "Greenwood Manor", ADDRESS, CONTACT);
        UUID charlieId = homeQService.createHouse(
                userRepository.findByTypedEmail("charlie@example.com").orElseThrow().getId(), "Beach House", ADDRESS,
                CONTACT)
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

        UserModel updated = adminUserService.updateUser(adminId, aliceId, " Alicia ", "Jones", " ");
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

        HouseModel house = adminService.createHouse(" Greenwood Manor ", "alice@example.com", ADDRESS, CONTACT);
        flush();
        UUID gateId = UuidCreator.getTimeOrderedEpoch();
        homeQService.addDevice(aliceId, house.getId(), gateId, "Gate", DeviceTypeEnum.GARAGE_DOOR, null,
                DeviceSetupStatusEnum.ACTIVE, "a".repeat(64), null, null, null);
        flush();

        assertThat(house.getName()).isEqualTo("Greenwood Manor");
        assertThat(house.getOwners()).extracting(UserModel::getId).containsExactly(aliceId);
        assertThat(adminService.updateHouse(house.getId(), "Greenwood", null, null).getName()).isEqualTo("Greenwood");
        assertThat(adminService.addResident(house.getId(), "charlie@example.com").getResidents())
                .extracting(UserModel::getName).containsExactly("Charlie");
        assertThatThrownBy(() -> adminService.addResident(house.getId(), "alice@example.com"))
                .isInstanceOf(HouseMemberConflictException.class);
        DeviceModel gate = adminService.updateDevice(house.getId(), gateId, " Front gate ", false, null);
        assertThat(gate.getName()).isEqualTo("Front gate");
        assertThat(gate.notifiesStatus()).isFalse();
        assertThat(gate.getType()).isEqualTo(DeviceTypeEnum.GARAGE_DOOR);
        assertThatThrownBy(() -> adminService.createHouse("Nowhere", "nobody@example.com", ADDRESS, CONTACT))
                .isInstanceOf(UserNotFoundException.class);
    }

    @Test
    void paymentNotice_isPushedToOwnersAndShownOnlyToThemUntilCleared() {
        UUID aliceId = userRepository.save(newUser("Alice")).getId();
        UUID charlieId = userRepository.save(newUser("Charlie")).getId();
        HouseModel house = homeQService.createHouse(aliceId, "Greenwood Manor", ADDRESS, CONTACT);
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
        HouseModel house = homeQService.createHouse(aliceId, "Greenwood Manor", ADDRESS, CONTACT);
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
        HouseModel house = homeQService.createHouse(aliceId, "Greenwood Manor", ADDRESS, CONTACT);
        HouseModel other = homeQService.createHouse(aliceId, "Beach House", ADDRESS, CONTACT);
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
        HouseModel house = homeQService.createHouse(aliceId, "Greenwood Manor", ADDRESS, CONTACT);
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

    private UserEntity newUser(String name, Role role) {
        UserEntity user = newUser(name);
        user.getRoles().add(role);
        return user;
    }

    private UserEntity newUser(String name) {
        UserEntity user = new UserEntity();
        user.setName(name);
        user.setSurname("Smith");
        user.setEmail(name.toLowerCase() + "@example.com");
        return user;
    }
}
