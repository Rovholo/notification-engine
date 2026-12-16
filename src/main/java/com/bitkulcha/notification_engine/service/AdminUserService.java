package com.bitkulcha.notification_engine.service;

import com.bitkulcha.notification_engine.domain.mapper.EntityModelMapper;
import com.bitkulcha.notification_engine.domain.model.HouseModel;
import com.bitkulcha.notification_engine.domain.model.Role;
import com.bitkulcha.notification_engine.domain.model.UserModel;
import com.bitkulcha.notification_engine.exception.RoleConflictException;
import com.bitkulcha.notification_engine.exception.UserNotFoundException;
import com.bitkulcha.notification_engine.repository.HouseRepository;
import com.bitkulcha.notification_engine.repository.UserRepository;
import com.bitkulcha.notification_engine.repository.entity.HouseEntity;
import com.bitkulcha.notification_engine.repository.entity.UserEntity;
import com.bitkulcha.notification_engine.security.RefreshTokenService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Support tasks on other people's accounts: finding them, their houses, fixing their details and disabling them. */
@Service
public class AdminUserService {

    private final UserRepository userRepository;
    private final HouseRepository houseRepository;
    private final RefreshTokenService refreshTokenService;
    private final SuperUserCheck superUserCheck;

    public AdminUserService(UserRepository userRepository, HouseRepository houseRepository,
                            RefreshTokenService refreshTokenService, SuperUserCheck superUserCheck) {
        this.superUserCheck = superUserCheck;
        this.userRepository = userRepository;
        this.houseRepository = houseRepository;
        this.refreshTokenService = refreshTokenService;
    }

    @Transactional(readOnly = true)
    public UserModel findByEmail(String email) {
        return userRepository.findByTypedEmail(email)
                .map(EntityModelMapper::toModel)
                .orElseThrow(() -> new UserNotFoundException("No user has that email"));
    }

    @Transactional(readOnly = true)
    public UserModel getUser(UUID userId) {
        return EntityModelMapper.toModel(findUser(userId));
    }

    /** Every house the user owns or lives in, by name. */
    @Transactional(readOnly = true)
    public List<HouseModel> housesOf(UUID userId) {
        findUser(userId);
        return houseRepository.findAllByMember(userId).stream()
                .sorted(Comparator.comparing(HouseEntity::getName))
                .map(EntityModelMapper::toModel)
                .toList();
    }

    /** Only a super user can change an admin's or super user's details. */
    @Transactional
    public UserModel updateUser(UUID actorId, UUID userId, String name, String surname, String cell) {
        UserEntity user = findUser(userId);
        protectAdmins(actorId, user);
        user.setName(name.strip());
        user.setSurname(surname.strip());
        user.setCell(cell == null || cell.isBlank() ? null : cell.strip());
        return EntityModelMapper.toModel(user);
    }

    /**
     * A disabled user can't log in or refresh, and their refresh tokens are revoked at once. An access token they
     * already have keeps working until it expires. An admin can't disable themselves, and only a super user can
     * disable or enable an admin or super user.
     */
    @Transactional
    public UserModel setDisabled(UUID adminId, UUID userId, boolean disabled) {
        UserEntity user = findUser(userId);
        protectAdmins(adminId, user);
        if (disabled && user.getId().equals(adminId)) {
            throw new RoleConflictException("You can't disable your own account");
        }
        if (!disabled) {
            user.setDisabledAt(null);
        } else if (user.getDisabledAt() == null) {
            user.setDisabledAt(Instant.now());
            refreshTokenService.revokeAll(userId);
        }
        return EntityModelMapper.toModel(user);
    }

    private void protectAdmins(UUID actorId, UserEntity user) {
        boolean privileged = user.getRoles().contains(Role.ADMIN) || user.getRoles().contains(Role.SUPER_USER);
        if (!privileged || user.getId().equals(actorId)) return;
        superUserCheck.require(actorId, "Only a super user can change an admin's account");
    }

    private UserEntity findUser(UUID userId) {
        return userRepository.findById(userId).orElseThrow(() -> new UserNotFoundException("No such user"));
    }
}
