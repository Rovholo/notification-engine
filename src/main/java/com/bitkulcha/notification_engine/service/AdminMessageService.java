package com.bitkulcha.notification_engine.service;

import com.bitkulcha.notification_engine.domain.enums.MessageChannelEnum;
import com.bitkulcha.notification_engine.domain.enums.MessageTargetEnum;
import com.bitkulcha.notification_engine.domain.model.AdminMessageModel;
import com.bitkulcha.notification_engine.domain.model.AdminMessageModelImmtbl;
import com.bitkulcha.notification_engine.domain.model.EmailMessageModelImmtbl;
import com.bitkulcha.notification_engine.domain.model.NotificationImmtbl;
import com.bitkulcha.notification_engine.domain.model.PushMessageModelImmtbl;
import com.bitkulcha.notification_engine.exception.HouseNotFoundException;
import com.bitkulcha.notification_engine.exception.MessageConflictException;
import com.bitkulcha.notification_engine.exception.UserNotFoundException;
import com.bitkulcha.notification_engine.repository.AdminMessageRepository;
import com.bitkulcha.notification_engine.repository.HouseRepository;
import com.bitkulcha.notification_engine.repository.UserRepository;
import com.bitkulcha.notification_engine.repository.entity.AdminMessageEntity;
import com.bitkulcha.notification_engine.repository.entity.HouseEntity;
import com.bitkulcha.notification_engine.repository.entity.UserEntity;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Pushes and emails from an admin to the service's own users: one user, a house's owners, a house's owners and
 * residents, or everyone. They never go to typed-in addresses or carry attachments, disabled accounts are left out,
 * and every send is recorded. Sending to everyone needs a super user and the number of people it will reach, so it
 * can't be done by mistake. Each email goes to one person, so nobody sees who else got it.
 */
@Slf4j
@Service
public class AdminMessageService {

    static final int PUSH_BATCH = 500;
    static final String PUSH_TOPIC = "admin";

    private final AdminMessageRepository messageRepository;
    private final UserRepository userRepository;
    private final HouseRepository houseRepository;
    private final FirebaseService firebaseService;
    private final EmailService emailService;
    private final SuperUserCheck superUserCheck;

    public AdminMessageService(AdminMessageRepository messageRepository, UserRepository userRepository,
                               HouseRepository houseRepository, FirebaseService firebaseService,
                               EmailService emailService, SuperUserCheck superUserCheck) {
        this.messageRepository = messageRepository;
        this.userRepository = userRepository;
        this.houseRepository = houseRepository;
        this.firebaseService = firebaseService;
        this.emailService = emailService;
        this.superUserCheck = superUserCheck;
    }

    @Transactional
    public AdminMessageModel send(UUID actorId, MessageChannelEnum channel, MessageTargetEnum target, String userEmail,
                                  UUID houseId, String title, String body, Integer expectedRecipients) {
        AdminMessageEntity message = new AdminMessageEntity();
        message.setChannel(channel);
        message.setTarget(target);
        message.setTitle(title.strip());
        message.setBody(body.strip());
        message.setSentBy(actorId);
        List<UserEntity> users = switch (target) {
            case USER -> {
                UserEntity user = userRepository.findByTypedEmail(userEmail == null ? "" : userEmail)
                        .orElseThrow(() -> new UserNotFoundException("No user has that email"));
                message.setTargetUserId(user.getId());
                yield List.of(user);
            }
            case HOUSE_OWNERS, HOUSE_MEMBERS -> {
                HouseEntity house = houseId == null ? null : houseRepository.findById(houseId).orElse(null);
                if (house == null) throw new HouseNotFoundException("No such house");
                message.setTargetHouseId(house.getId());
                yield target == MessageTargetEnum.HOUSE_OWNERS ? List.copyOf(house.getOwners())
                        : Stream.concat(house.getOwners().stream(), house.getResidents().stream()).toList();
            }
            case EVERYONE -> {
                superUserCheck.require(actorId, "Only a super user can send to everyone");
                yield userRepository.findAll();
            }
        };
        List<UserEntity> recipients = active(users);
        if (recipients.isEmpty()) throw new MessageConflictException("Nobody would get this message");
        if (target == MessageTargetEnum.EVERYONE
                && (expectedRecipients == null || expectedRecipients != recipients.size())) {
            throw new MessageConflictException("This would reach " + recipients.size()
                    + " people; send it again with expectedRecipients " + recipients.size() + " to confirm");
        }
        message.setRecipients(recipients.size());
        message.setFailed(channel == MessageChannelEnum.PUSH ? push(recipients, message) : email(recipients, message));
        message.setSentAt(Instant.now());
        return toModel(messageRepository.save(message));
    }

    @Transactional(readOnly = true)
    public List<AdminMessageModel> messages() {
        return messageRepository.findAllByOrderBySentAtDesc().stream().map(AdminMessageService::toModel).toList();
    }

    private int push(List<UserEntity> recipients, AdminMessageEntity message) {
        int failed = 0;
        for (int start = 0; start < recipients.size(); start += PUSH_BATCH) {
            List<UserEntity> batch = recipients.subList(start, Math.min(start + PUSH_BATCH, recipients.size()));
            try {
                firebaseService.sendMessage(batch.stream().map(user -> user.getId().toString()).toList(),
                        PushMessageModelImmtbl.builder()
                                .topic(PUSH_TOPIC)
                                .notification(NotificationImmtbl.builder()
                                        .title(message.getTitle()).body(message.getBody()).build())
                                .build());
            } catch (RuntimeException e) {
                log.error("Could not push an admin message to {} users", batch.size(), e);
                failed += batch.size();
            }
        }
        return failed;
    }

    private int email(List<UserEntity> recipients, AdminMessageEntity message) {
        int failed = 0;
        for (UserEntity user : recipients) {
            try {
                emailService.sendEmail(EmailMessageModelImmtbl.builder()
                        .addTo(user.getEmail())
                        .subject(message.getTitle())
                        .body("Hi " + user.getName() + ",\n\n" + message.getBody() + "\n\nThe HomeQ team")
                        .build());
            } catch (RuntimeException e) {
                log.error("Could not email an admin message to user {}", user.getId(), e);
                failed++;
            }
        }
        return failed;
    }

    /** Each user once, leaving out disabled accounts. */
    private static List<UserEntity> active(List<UserEntity> users) {
        Map<UUID, UserEntity> unique = new LinkedHashMap<>();
        users.stream()
                .filter(user -> user.getDisabledAt() == null)
                .sorted(Comparator.comparing(UserEntity::getEmail))
                .forEach(user -> unique.putIfAbsent(user.getId(), user));
        return List.copyOf(unique.values());
    }

    private static AdminMessageModel toModel(AdminMessageEntity message) {
        return AdminMessageModelImmtbl.builder()
                .id(message.getId())
                .channel(message.getChannel())
                .target(message.getTarget())
                .targetUserId(Optional.ofNullable(message.getTargetUserId()))
                .targetHouseId(Optional.ofNullable(message.getTargetHouseId()))
                .title(message.getTitle())
                .body(message.getBody())
                .recipients(message.getRecipients())
                .failed(message.getFailed())
                .sentBy(Optional.ofNullable(message.getSentBy()))
                .sentAt(message.getSentAt())
                .build();
    }
}
