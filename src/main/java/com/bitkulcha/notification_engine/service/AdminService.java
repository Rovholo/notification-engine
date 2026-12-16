package com.bitkulcha.notification_engine.service;

import com.bitkulcha.notification_engine.domain.enums.HouseFeatureEnum;
import com.bitkulcha.notification_engine.domain.mapper.EntityModelMapper;
import com.bitkulcha.notification_engine.domain.model.BrokerModel;
import com.bitkulcha.notification_engine.domain.model.DeviceModel;
import com.bitkulcha.notification_engine.domain.model.HouseModel;
import com.bitkulcha.notification_engine.domain.model.Role;
import com.bitkulcha.notification_engine.domain.model.UserModel;
import com.bitkulcha.notification_engine.exception.BrokerMoveConflictException;
import com.bitkulcha.notification_engine.exception.BrokerNotFoundException;
import com.bitkulcha.notification_engine.exception.DeviceNotFoundException;
import com.bitkulcha.notification_engine.exception.HouseMemberConflictException;
import com.bitkulcha.notification_engine.exception.HouseNotFoundException;
import com.bitkulcha.notification_engine.exception.RoleConflictException;
import com.bitkulcha.notification_engine.exception.UserNotFoundException;
import com.bitkulcha.notification_engine.repository.BrokerRepository;
import com.bitkulcha.notification_engine.repository.HouseRepository;
import com.bitkulcha.notification_engine.repository.UserRepository;
import com.bitkulcha.notification_engine.repository.entity.BrokerEntity;
import com.bitkulcha.notification_engine.repository.entity.DeviceEntity;
import com.bitkulcha.notification_engine.repository.entity.HouseEntity;
import com.bitkulcha.notification_engine.repository.entity.UserEntity;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Support operations across every house and user. Callers must already be checked for the ADMIN role. */
@Service
public class AdminService {

    private static final Sort BY_NAME = Sort.by("name");
    private static final Sort BY_EMAIL = Sort.by("email");

    private final HouseRepository houseRepository;
    private final UserRepository userRepository;
    private final BrokerRepository brokerRepository;
    private final BrokerService brokerService;
    private final DeviceSecretRotation rotation;
    private final HouseBrokerMove brokerMove;
    private final HouseHomeAssistantSwitch homeAssistantSwitch;

    public AdminService(HouseRepository houseRepository, UserRepository userRepository,
                        BrokerRepository brokerRepository, BrokerService brokerService,
                        DeviceSecretRotation rotation, HouseBrokerMove brokerMove,
                        HouseHomeAssistantSwitch homeAssistantSwitch) {
        this.houseRepository = houseRepository;
        this.userRepository = userRepository;
        this.brokerRepository = brokerRepository;
        this.brokerService = brokerService;
        this.rotation = rotation;
        this.brokerMove = brokerMove;
        this.homeAssistantSwitch = homeAssistantSwitch;
    }

    @Transactional(readOnly = true)
    public List<HouseModel> listHouses() {
        return houseRepository.findAll(BY_NAME).stream().map(EntityModelMapper::toModel).toList();
    }

    @Transactional(readOnly = true)
    public HouseModel getHouse(UUID houseId) {
        return EntityModelMapper.toModel(findHouse(houseId));
    }

    @Transactional
    public void deleteHouse(UUID houseId) {
        houseRepository.delete(findHouse(houseId));
    }

    /** Makes a user an owner, moving them from resident if they live in the house. */
    @Transactional
    public HouseModel addOwner(UUID houseId, String email) {
        HouseEntity house = findHouse(houseId);
        UserEntity user = userRepository.findByTypedEmail(email)
                .orElseThrow(() -> new UserNotFoundException("No user has that email"));
        if (contains(house.getOwners(), user.getId())) {
            throw new HouseMemberConflictException("That user already owns this house");
        }
        house.getResidents().removeIf(resident -> resident.getId().equals(user.getId()));
        house.getOwners().add(user);
        return EntityModelMapper.toModel(house);
    }

    /** Creates a house for a user who can't do it themselves; they own it and see it in the app. */
    @Transactional
    public HouseModel createHouse(String name, String ownerEmail) {
        UserEntity owner = userRepository.findByTypedEmail(ownerEmail)
                .orElseThrow(() -> new UserNotFoundException("No user has that email"));
        HouseEntity house = new HouseEntity();
        house.setName(name.strip());
        house.getOwners().add(owner);
        return EntityModelMapper.toModel(houseRepository.save(house));
    }

    @Transactional
    public HouseModel renameHouse(UUID houseId, String name) {
        HouseEntity house = findHouse(houseId);
        house.setName(name.strip());
        return EntityModelMapper.toModel(house);
    }

    /** Adds a resident for the owners. An admin isn't held to the house's resident limit. */
    @Transactional
    public HouseModel addResident(UUID houseId, String email) {
        HouseEntity house = findHouse(houseId);
        UserEntity user = userRepository.findByTypedEmail(email)
                .orElseThrow(() -> new UserNotFoundException("No user has that email"));
        if (contains(house.getOwners(), user.getId()) || contains(house.getResidents(), user.getId())) {
            throw new HouseMemberConflictException("That user already belongs to this house");
        }
        house.getResidents().add(user);
        return EntityModelMapper.toModel(house);
    }

    /**
     * Renames a device or changes who gets its pushes. Its type stays, since the board was set up for it and only
     * setting the board up again can change it.
     */
    @Transactional
    public DeviceModel updateDevice(UUID houseId, UUID deviceId, String name, Boolean notifyStatus,
                                    Boolean notifyConnection) {
        HouseEntity house = findHouse(houseId);
        DeviceEntity device = house.getDevices().stream()
                .filter(d -> d.getId().equals(deviceId))
                .findFirst()
                .orElseThrow(() -> new DeviceNotFoundException("No such device in this house"));
        if (name != null && !name.isBlank()) device.setName(name.strip());
        if (notifyStatus != null) device.setNotifyStatus(notifyStatus);
        if (notifyConnection != null) device.setNotifyConnection(notifyConnection);
        return EntityModelMapper.toModel(device);
    }

    /** Removes an owner, keeping at least one so the house can still be managed from the app. */
    @Transactional
    public void removeOwner(UUID houseId, UUID userId) {
        HouseEntity house = findHouse(houseId);
        if (!contains(house.getOwners(), userId)) {
            throw new UserNotFoundException("That user doesn't own this house");
        }
        if (house.getOwners().size() == 1) {
            throw new HouseMemberConflictException("A house must keep an owner; delete the house instead");
        }
        house.getOwners().removeIf(owner -> owner.getId().equals(userId));
        rotation.rotate(house);
    }

    @Transactional
    public void removeResident(UUID houseId, UUID userId) {
        HouseEntity house = findHouse(houseId);
        if (!house.getResidents().removeIf(resident -> resident.getId().equals(userId))) {
            throw new UserNotFoundException("That user doesn't live in this house");
        }
        rotation.rotate(house);
    }

    /** Removes a device with every other channel on its board, and switches the house if it only waited for them. */
    @Transactional
    public void removeDevice(UUID houseId, UUID deviceId) {
        HouseEntity house = findHouse(houseId);
        DeviceEntity device = house.getDevices().stream()
                .filter(d -> d.getId().equals(deviceId))
                .findFirst()
                .orElseThrow(() -> new DeviceNotFoundException("No such device in this house"));
        house.boardOf(device).forEach(house.getDevices()::remove);
        brokerMove.finishIfMoved(house);
    }

    @Transactional(readOnly = true)
    public List<BrokerModel> listBrokers() {
        return brokerRepository.findAll(BY_NAME).stream().map(EntityModelMapper::toModel).toList();
    }

    @Transactional
    public BrokerModel createBroker(String name, String server, String username, String password, boolean secure) {
        BrokerEntity broker = new BrokerEntity();
        broker.setName(name.strip());
        broker.setServer(server.strip());
        broker.setUsername(username);
        broker.setPassword(password);
        broker.setSecure(secure);
        return EntityModelMapper.toModel(brokerRepository.save(broker));
    }

    /**
     * Starts moving a house to another broker. Only brokers on the default broker's server are allowed, since that is
     * the server this service listens to for device messages.
     */
    @Transactional
    public HouseModel moveHouseBroker(UUID houseId, UUID brokerId) {
        HouseEntity house = findHouse(houseId);
        BrokerEntity broker = brokerRepository.findById(brokerId)
                .orElseThrow(() -> new BrokerNotFoundException("No such broker"));
        if (house.getPendingBroker() != null) {
            throw new BrokerMoveConflictException("This house is already moving to another broker");
        }
        BrokerModel standard = brokerService.getDefaultBroker();
        UUID current = house.getBroker() != null ? house.getBroker().getId() : standard.getId();
        if (current.equals(brokerId)) {
            throw new BrokerMoveConflictException("This house already uses that broker");
        }
        if (!broker.getServer().equalsIgnoreCase(standard.getServer())) {
            throw new BrokerMoveConflictException("The broker must be on the default broker's server");
        }
        brokerMove.start(house, broker);
        return EntityModelMapper.toModel(house);
    }

    /**
     * Suspends a house instead of deleting it: members can still see it and leave it, but its apps lose its device
     * secrets and broker login and it gets no notifications. Suspending again only updates the message.
     */
    @Transactional
    public HouseModel suspendHouse(UUID houseId, String message) {
        HouseEntity house = findHouse(houseId);
        if (house.getSuspendedAt() == null) house.setSuspendedAt(Instant.now());
        house.setSuspensionMessage(message == null || message.isBlank() ? null : message.strip());
        return EntityModelMapper.toModel(house);
    }

    @Transactional
    public HouseModel resumeHouse(UUID houseId) {
        HouseEntity house = findHouse(houseId);
        house.setSuspendedAt(null);
        house.setSuspensionMessage(null);
        return EntityModelMapper.toModel(house);
    }

    /** Turns a feature on or off for one house, or with null back to the feature's default. */
    @Transactional
    public HouseModel setFeature(UUID houseId, HouseFeatureEnum feature, Boolean enabled) {
        HouseEntity house = findHouse(houseId);
        if (enabled == null) {
            house.getFeatures().remove(feature);
        } else {
            house.getFeatures().put(feature, enabled);
        }
        return EntityModelMapper.toModel(house);
    }

    /** Overrides the default limits for one house. A null limit goes back to the default. */
    @Transactional
    public HouseModel setLimits(UUID houseId, Integer maxDevices, Integer maxResidents) {
        HouseEntity house = findHouse(houseId);
        house.setMaxDevices(maxDevices);
        house.setMaxResidents(maxResidents);
        return EntityModelMapper.toModel(house);
    }

    /** Turns Home Assistant on or off for a house's boards. Setting what the house already has changes nothing. */
    @Transactional
    public HouseModel setHomeAssistant(UUID houseId, boolean allowed) {
        HouseEntity house = findHouse(houseId);
        homeAssistantSwitch.set(house, allowed);
        return EntityModelMapper.toModel(house);
    }

    @Transactional(readOnly = true)
    public List<UserModel> listUsers() {
        return userRepository.findAll(BY_EMAIL).stream().map(EntityModelMapper::toModel).toList();
    }

    /** Replaces a user's roles. An admin can't drop their own ADMIN role, so someone can always manage the service. */
    @Transactional
    public UserModel setRoles(UUID adminId, UUID userId, Set<Role> roles) {
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new UserNotFoundException("No such user"));
        if (user.getId().equals(adminId) && !roles.contains(Role.ADMIN)) {
            throw new RoleConflictException("You can't remove your own admin role");
        }
        user.getRoles().clear();
        user.getRoles().addAll(roles);
        return EntityModelMapper.toModel(user);
    }

    private HouseEntity findHouse(UUID houseId) {
        return houseRepository.findById(houseId).orElseThrow(() -> new HouseNotFoundException("No such house"));
    }

    private static boolean contains(Collection<UserEntity> users, UUID userId) {
        return users.stream().anyMatch(user -> user.getId().equals(userId));
    }
}
