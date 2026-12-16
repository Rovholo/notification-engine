package com.bitkulcha.notification_engine.service;

import com.bitkulcha.notification_engine.domain.enums.DeviceConnectionEnum;
import com.bitkulcha.notification_engine.domain.enums.DeviceSetupStatusEnum;
import com.bitkulcha.notification_engine.domain.enums.DeviceTypeEnum;
import com.bitkulcha.notification_engine.domain.enums.HouseFeatureEnum;
import com.bitkulcha.notification_engine.domain.enums.StatusChangeEnum;
import com.bitkulcha.notification_engine.domain.mapper.EntityModelMapper;
import com.bitkulcha.notification_engine.domain.model.AddressModel;
import com.bitkulcha.notification_engine.domain.model.DeviceModel;
import com.bitkulcha.notification_engine.domain.model.DeviceModelImmtbl;
import com.bitkulcha.notification_engine.domain.model.HouseModel;
import com.bitkulcha.notification_engine.domain.model.HouseModelImmtbl;
import com.bitkulcha.notification_engine.domain.model.UserModel;
import com.bitkulcha.notification_engine.exception.BrokerMoveConflictException;
import com.bitkulcha.notification_engine.exception.DeviceIdConflictException;
import com.bitkulcha.notification_engine.exception.DeviceNotFoundException;
import com.bitkulcha.notification_engine.exception.DeviceSecretConflictException;
import com.bitkulcha.notification_engine.exception.FeatureDisabledException;
import com.bitkulcha.notification_engine.exception.HomeAssistantConflictException;
import com.bitkulcha.notification_engine.exception.HouseAccessDeniedException;
import com.bitkulcha.notification_engine.exception.HouseMemberConflictException;
import com.bitkulcha.notification_engine.exception.HouseNotFoundException;
import com.bitkulcha.notification_engine.exception.HouseSuspendedException;
import com.bitkulcha.notification_engine.exception.InvalidCredentialsException;
import com.bitkulcha.notification_engine.exception.InvalidDeviceIdException;
import com.bitkulcha.notification_engine.exception.UserNotFoundException;
import com.bitkulcha.notification_engine.repository.DeviceRepository;
import com.bitkulcha.notification_engine.repository.HouseRepository;
import com.bitkulcha.notification_engine.repository.UserRepository;
import com.bitkulcha.notification_engine.repository.entity.BrokerEntity;
import com.bitkulcha.notification_engine.repository.entity.DeviceEntity;
import com.bitkulcha.notification_engine.repository.entity.HouseEntity;
import com.bitkulcha.notification_engine.repository.entity.UserEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class HomeQService {

    public static final String SHELLY_BOARD_PREFIX = "shelly:";

    final HouseRepository houseRepository;
    final UserRepository userRepository;
    final DeviceRepository deviceRepository;

    static final String OFFLINE = "offline";
    final DeviceSecretRotation rotation;
    final HouseBrokerMove brokerMove;
    final HouseHomeAssistantSwitch homeAssistantSwitch;
    final HouseLimits limits;
    final HouseCreator houseCreator;

    public HomeQService(HouseRepository houseRepository, UserRepository userRepository,
                        DeviceRepository deviceRepository, DeviceSecretRotation rotation,
                        HouseBrokerMove brokerMove, HouseHomeAssistantSwitch homeAssistantSwitch,
                        HouseLimits limits, HouseCreator houseCreator) {
        this.houseCreator = houseCreator;
        this.houseRepository = houseRepository;
        this.userRepository = userRepository;
        this.deviceRepository = deviceRepository;
        this.rotation = rotation;
        this.brokerMove = brokerMove;
        this.homeAssistantSwitch = homeAssistantSwitch;
        this.limits = limits;
    }

    @Transactional(readOnly = true)
    public List<HouseModel> getHousesForMember(UUID userId) {
        return houseRepository.findAllByMember(userId).stream()
                .sorted(Comparator.comparing(HouseEntity::getName))
                .map(house -> visibleTo(EntityModelMapper.toModel(house), userId))
                .toList();
    }

    /**
     * Residents see who owns the house but not who else lives there, its payment notice or its contact number.
     * Owners see everything.
     * A suspended house is shown without its device secrets and broker login, so apps can no longer control its
     * devices.
     */
    private static HouseModel visibleTo(HouseModel house, UUID userId) {
        boolean owner = house.getOwners().stream().anyMatch(user -> user.getId().equals(userId));
        HouseModel visible = owner ? house : HouseModelImmtbl.copyOf(house)
                .withResidents(List.of())
                .withContactNumber(Optional.empty())
                .withPaymentNoticeAt(Optional.empty())
                .withPaymentNoticeMessage(Optional.empty());
        if (!visible.isSuspended()) return visible;
        return HouseModelImmtbl.copyOf(visible)
                .withBroker(Optional.empty())
                .withPendingBroker(Optional.empty())
                .withDevices(visible.getDevices().stream()
                        .map(device -> (DeviceModel) DeviceModelImmtbl.copyOf(device)
                                .withSecret(Optional.empty())
                                .withPendingSecret(Optional.empty()))
                        .toList());
    }

    @Transactional
    public HouseModel createHouse(UUID ownerId, String name, AddressModel address, String contactNumber) {
        UserEntity owner = userRepository.findById(ownerId)
                .orElseThrow(() -> new InvalidCredentialsException("User no longer exists"));
        return visibleTo(houseCreator.create(owner, name, address, contactNumber), ownerId);
    }

    /** Owners change their house's name, address or contact number. */
    @Transactional
    public HouseModel updateHouse(UUID userId, UUID houseId, String name, AddressModel address,
                                  String contactNumber) {
        HouseEntity house = findHouseAsOwner(userId, houseId, "Only owners can change a house's details");
        house.setName(name.strip());
        house.setAddress(EntityModelMapper.toEmbeddable(address));
        house.setContactNumber(contactNumber.strip());
        return visibleTo(EntityModelMapper.toModel(house), userId);
    }

    @Transactional
    public DeviceModel addDevice(UUID userId, UUID houseId, UUID deviceId, String name, DeviceTypeEnum type,
                                 String status, DeviceSetupStatusEnum setupStatus, String secret,
                                 UUID hardwareId, Integer channel, String boardId) {
        // Time ordered ids keep inserts at the end of the primary key index, like the ones the server makes.
        if (deviceId != null && deviceId.version() != 7) {
            throw new InvalidDeviceIdException("Device id must be a UUIDv7");
        }
        HouseEntity house = findHouseAsOwner(userId, houseId, "Only owners can add devices to a house");

        DeviceEntity device = deviceId == null ? null : findDevice(house, deviceId).orElse(null);
        if (device == null) {
            if (deviceId != null && houseRepository.existsDeviceById(deviceId)) {
                throw new DeviceIdConflictException("Device id is already in use");
            }
            if (boardId != null && boardId.startsWith(SHELLY_BOARD_PREFIX) && !house.isEnabled(HouseFeatureEnum.SHELLY)) {
                throw new FeatureDisabledException("Shelly devices are turned off for this house");
            }
            limits.checkNewBoard(house, hardwareId != null ? hardwareId : deviceId);
            device = new DeviceEntity();
            if (deviceId != null) device.setId(deviceId);
            device.setHouse(house);
            // Persisted by the cascade on HouseEntity.devices. Calling save() would merge a copy, because the id is
            // pre-assigned, and the copy would clash with this instance when the cascade runs.
            house.getDevices().add(device);
        }
        device.setName(name.strip());
        device.setType(type);
        device.setStatus(status);
        // A retry without a secret, e.g. a device saved while offline, keeps the one the device was set up with.
        if (secret != null) {
            device.setSecret(secret);
            device.setPendingSecret(null);
            device.setRotateAgain(false);
            brokerMove.waitForMove(house, device);
        }
        device.setHardwareId(hardwareId);
        device.setChannel(channel);
        if (boardId != null) device.setBoardId(boardId);
        if (secret != null) homeAssistantSwitch.waitForChange(house, device);
        // New devices haven't been sent their wifi/broker details yet unless the caller says otherwise.
        device.setSetupStatus(setupStatus != null ? setupStatus : DeviceSetupStatusEnum.ADDED);
        return EntityModelMapper.toModel(device);
    }

    @Transactional
    public DeviceModel claimDeviceSecret(UUID userId, UUID houseId, UUID deviceId, String secret) {
        HouseEntity house = findHouseAsOwner(userId, houseId, "Only owners can secure devices in a house");
        DeviceEntity device = findDevice(house, deviceId)
                .orElseThrow(() -> new DeviceNotFoundException("No such device in this house"));

        if (device.getSecret() == null) device.setSecret(secret);
        return EntityModelMapper.toModel(device);
    }

    /**
     * Records that a member's app moved a board to the broker its house is moving to, for every channel on it. The
     * house switches once no device is left waiting. Confirming the broker the house already uses changes nothing,
     * so a retry after a lost response is safe.
     */
    @Transactional
    public DeviceModel commitDeviceBroker(UUID userId, UUID houseId, UUID deviceId, UUID brokerId) {
        HouseEntity house = findHouseAsMember(userId, houseId);
        DeviceEntity device = findDevice(house, deviceId)
                .orElseThrow(() -> new DeviceNotFoundException("No such device in this house"));

        BrokerEntity pending = house.getPendingBroker();
        if (pending != null && pending.getId().equals(brokerId)) {
            brokerMove.moved(house, device);
        } else if (house.getBroker() == null || !house.getBroker().getId().equals(brokerId)) {
            throw new BrokerMoveConflictException("This house isn't moving to that broker");
        }
        return EntityModelMapper.toModel(device);
    }

    /**
     * Records that a board was switched to the house's Home Assistant setting, for every channel on it. Confirming it
     * again changes nothing, so a retry after a lost response is safe.
     */
    @Transactional
    public DeviceModel commitDeviceHomeAssistant(UUID userId, UUID houseId, UUID deviceId, boolean allowed) {
        HouseEntity house = findHouseAsMember(userId, houseId);
        DeviceEntity device = findDevice(house, deviceId)
                .orElseThrow(() -> new DeviceNotFoundException("No such device in this house"));

        if (!homeAssistantSwitch.changed(house, device, allowed)) {
            throw new HomeAssistantConflictException("Home Assistant is turned "
                    + (house.isHomeAssistantAllowed() ? "on" : "off") + " for this house");
        }
        return EntityModelMapper.toModel(device);
    }

    /**
     * Records that a board now uses its pending secret, for every channel on it. Confirming the secret a board
     * already uses changes nothing, so a retry after a lost response is safe.
     */
    @Transactional
    public DeviceModel commitDeviceSecret(UUID userId, UUID houseId, UUID deviceId, String secret) {
        HouseEntity house = findHouseAsMember(userId, houseId);
        DeviceEntity device = findDevice(house, deviceId)
                .orElseThrow(() -> new DeviceNotFoundException("No such device in this house"));

        if (secret.equals(device.getSecret())) return EntityModelMapper.toModel(device);
        if (!secret.equals(device.getPendingSecret())) {
            throw new DeviceSecretConflictException("That is not the secret this device is moving to");
        }
        String next = device.isRotateAgain() ? rotation.newSecret() : null;
        for (DeviceEntity channel : house.boardOf(device)) {
            channel.setSecret(secret);
            channel.setPendingSecret(next);
            channel.setRotateAgain(false);
        }
        return EntityModelMapper.toModel(device);
    }

    @Transactional
    public DeviceModel updateDevice(UUID userId, UUID houseId, UUID deviceId, String name, DeviceTypeEnum type,
                                    DeviceSetupStatusEnum setupStatus) {
        return updateDevice(userId, houseId, deviceId, name, type, setupStatus, null, null);
    }

    @Transactional
    public DeviceModel updateDevice(UUID userId, UUID houseId, UUID deviceId, String name, DeviceTypeEnum type,
                                    DeviceSetupStatusEnum setupStatus, Boolean notifyStatus,
                                    Boolean notifyConnection) {
        HouseEntity house = findHouseAsOwner(userId, houseId, "Only owners can update devices in a house");
        DeviceEntity device = findDevice(house, deviceId)
                .orElseThrow(() -> new DeviceNotFoundException("No such device in this house"));

        device.setName(name.strip());
        device.setType(type);
        device.setSetupStatus(setupStatus);
        if (notifyStatus != null) device.setNotifyStatus(notifyStatus);
        if (notifyConnection != null) device.setNotifyConnection(notifyConnection);
        return EntityModelMapper.toModel(device);
    }

    /**
     * Stores the status a device reported and says whether it is a change from the last one stored. A device that
     * had no status yet, or was only known as offline, gets its first status, which is not a change.
     */
    @Transactional
    public StatusChangeEnum recordStatus(UUID houseId, UUID deviceId, String status) {
        Optional<DeviceEntity> device = deviceRepository.findInHouse(houseId, deviceId);
        if (device.isEmpty()) return StatusChangeEnum.UNKNOWN_DEVICE;
        String previous = device.get().getStatus();
        if (status.equals(previous)) return StatusChangeEnum.UNCHANGED;
        int updated = previous == null
                ? deviceRepository.setFirstStatus(houseId, deviceId, status)
                : deviceRepository.replaceStatus(houseId, deviceId, previous, status);
        if (updated == 0) return StatusChangeEnum.UNCHANGED;
        return previous == null || OFFLINE.equals(previous) ? StatusChangeEnum.FIRST : StatusChangeEnum.CHANGED;
    }

    @Transactional
    public UserModel addResident(UUID userId, UUID houseId, String email) {
        HouseEntity house = findHouseAsOwner(userId, houseId, "Only owners can add residents to a house");
        UserEntity resident = userRepository.findByTypedEmail(email)
                .orElseThrow(() -> new UserNotFoundException("No user has that email"));
        if (isMember(house, resident.getId())) {
            throw new HouseMemberConflictException("That user already belongs to this house");
        }
        limits.checkNewResident(house);
        house.getResidents().add(resident);
        house.touch();
        return EntityModelMapper.toModel(resident);
    }

    @Transactional
    public void removeResident(UUID userId, UUID houseId, UUID residentId) {
        HouseEntity house = findHouseAsOwner(userId, houseId, "Only owners can remove residents from a house");
        if (!house.getResidents().removeIf(resident -> resident.getId().equals(residentId))) {
            throw new UserNotFoundException("No such resident in this house");
        }
        house.touch();
        rotation.rotate(house);
    }

    /** A resident leaves a house. Owners can't, so a house always keeps an owner; an admin can remove one. */
    @Transactional
    public void leaveHouse(UUID userId, UUID houseId) {
        HouseEntity house = findAnyHouseAsMember(userId, houseId);
        if (containsUser(house.getOwners(), userId)) {
            throw new HouseAccessDeniedException("Owners can't leave a house");
        }
        house.getResidents().removeIf(resident -> resident.getId().equals(userId));
        house.touch();
        rotation.rotate(house);
    }

    @Transactional
    public boolean activateAddedDevice(UUID houseId, UUID deviceId) {
        return houseRepository.findById(houseId)
                .flatMap(house -> findDevice(house, deviceId))
                .filter(device -> device.getSetupStatus() == DeviceSetupStatusEnum.ADDED)
                .map(device -> {
                    device.setSetupStatus(DeviceSetupStatusEnum.ACTIVE);
                    return true;
                })
                .orElse(false);
    }

    /**
     * Puts a device that was reset with its button back to waiting for setup, so the app offers to set it up again.
     * Its stored status goes back to offline, so the status it reports after setup is a first status, not a change.
     */
    @Transactional
    public boolean markDeviceReset(UUID houseId, UUID deviceId) {
        return deviceRepository.findInHouse(houseId, deviceId)
                .filter(device -> device.getSetupStatus() == DeviceSetupStatusEnum.ACTIVE)
                .map(device -> {
                    device.setSetupStatus(DeviceSetupStatusEnum.ADDED);
                    device.setStatus(OFFLINE);
                    return true;
                })
                .orElse(false);
    }

    /**
     * Records that a device was just heard from. A retained message may be old, so it only counts for the first
     * channel of a board that has a last will on that topic: the broker would have replaced it with the will had the
     * board dropped since. Shelly boards report their connection on their own topic instead.
     */
    @Transactional
    public void markOnline(UUID houseId, UUID deviceId, boolean retained, Instant now) {
        if (!retained) {
            deviceRepository.markOnline(houseId, deviceId, DeviceConnectionEnum.ONLINE, now);
            return;
        }
        deviceRepository.findInHouse(houseId, deviceId)
                .filter(device -> device.getHardwareId() == null || device.getHardwareId().equals(device.getId()))
                .filter(device -> device.getBoardId() == null || !device.getBoardId().startsWith(SHELLY_BOARD_PREFIX))
                .ifPresent(device -> deviceRepository.setBoardConnection(houseId, deviceId, DeviceConnectionEnum.ONLINE));
    }

    @Transactional
    public void markBoardOffline(UUID houseId, UUID boardDeviceId) {
        deviceRepository.setBoardConnection(houseId, boardDeviceId, DeviceConnectionEnum.OFFLINE);
    }

    @Transactional
    public void recordShellyConnection(UUID houseId, String shellyId, boolean online, Instant now) {
        deviceRepository.setConnectionByBoardId(houseId, SHELLY_BOARD_PREFIX + shellyId,
                online ? DeviceConnectionEnum.ONLINE : DeviceConnectionEnum.OFFLINE, online, now);
    }

    @Transactional(readOnly = true)
    public Optional<HouseModel> findHouse(UUID houseId) {
        return houseRepository.findById(houseId).map(EntityModelMapper::toModel);
    }

    private static Optional<DeviceEntity> findDevice(HouseEntity house, UUID deviceId) {
        return house.getDevices().stream().filter(d -> d.getId().equals(deviceId)).findFirst();
    }

    /** A house the user belongs to that isn't suspended: a suspended house can only be seen and left. */
    private HouseEntity findHouseAsMember(UUID userId, UUID houseId) {
        HouseEntity house = findAnyHouseAsMember(userId, houseId);
        if (house.getSuspendedAt() != null) {
            throw new HouseSuspendedException(house.getSuspensionMessage() != null
                    ? house.getSuspensionMessage() : "This house is suspended");
        }
        return house;
    }

    private HouseEntity findAnyHouseAsMember(UUID userId, UUID houseId) {
        return houseRepository.findById(houseId)
                .filter(h -> isMember(h, userId))
                // Non-members get the same 404 as a missing house so house ids can't be probed.
                .orElseThrow(() -> new HouseNotFoundException("No such house"));
    }

    private HouseEntity findHouseAsOwner(UUID userId, UUID houseId, String notOwnerMessage) {
        HouseEntity house = findHouseAsMember(userId, houseId);
        if (!containsUser(house.getOwners(), userId)) {
            throw new HouseAccessDeniedException(notOwnerMessage);
        }
        return house;
    }

    private static boolean isMember(HouseEntity house, UUID userId) {
        return containsUser(house.getOwners(), userId) || containsUser(house.getResidents(), userId);
    }

    private static boolean containsUser(Collection<UserEntity> users, UUID userId) {
        return users.stream().anyMatch(user -> user.getId().equals(userId));
    }
}
