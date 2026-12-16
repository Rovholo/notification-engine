package com.bitkulcha.notification_engine.service;

import com.bitkulcha.notification_engine.domain.model.AddressModel;
import com.bitkulcha.notification_engine.domain.model.EmailMessageModelImmtbl;
import com.bitkulcha.notification_engine.domain.model.NotificationImmtbl;
import com.bitkulcha.notification_engine.domain.model.PushMessageModelImmtbl;
import com.bitkulcha.notification_engine.domain.mapper.EntityModelMapper;
import com.bitkulcha.notification_engine.repository.HouseRepository;
import com.bitkulcha.notification_engine.repository.entity.HouseEntity;
import com.bitkulcha.notification_engine.repository.entity.UserEntity;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;
import java.util.UUID;

/**
 * Tells a new house's owners, by push and email, that a technician will call to arrange installing their devices,
 * and emails the installation team if homeq.installations-email is set. It runs after the house is saved and off the
 * request, so a slow or failing mail server never stops anyone making a house.
 */
@Slf4j
@Component
public class InstallationNotifier {

    static final String PUSH_TITLE = "Installation requested";
    static final String OWNER_SUBJECT = "We'll be in touch to install your HomeQ devices";
    static final String TEAM_SUBJECT = "New installation request: ";

    private final HouseRepository houseRepository;
    private final FirebaseService firebaseService;
    private final EmailService emailService;
    private final String teamEmail;

    public InstallationNotifier(HouseRepository houseRepository, FirebaseService firebaseService,
                                EmailService emailService,
                                @Value("${homeq.installations-email:}") String teamEmail) {
        this.houseRepository = houseRepository;
        this.firebaseService = firebaseService;
        this.emailService = emailService;
        this.teamEmail = teamEmail;
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public void onHouseCreated(HouseCreatedEvent event) {
        send(event.houseId());
    }

    @Transactional(readOnly = true)
    public void send(UUID houseId) {
        HouseEntity house = houseRepository.findById(houseId).orElse(null);
        if (house == null) return;
        String address = EntityModelMapper.toModel(house.getAddress()).map(AddressModel::lines)
                .map(lines -> String.join(", ", lines)).orElse("");
        String message = "Thanks for adding " + house.getName() + ". A technician will contact you on "
                + house.getContactNumber() + " to arrange installing your devices.";
        List<UserEntity> owners = List.copyOf(house.getOwners());
        try {
            firebaseService.sendMessage(owners.stream().map(owner -> owner.getId().toString()).toList(),
                    PushMessageModelImmtbl.builder()
                            .topic(house.getId().toString())
                            .collapseKey(house.getId() + "-installation")
                            .notification(NotificationImmtbl.builder().title(PUSH_TITLE).body(message).build())
                            .build());
        } catch (RuntimeException e) {
            log.error("Could not push the installation notice for house {}", houseId, e);
        }
        for (UserEntity owner : owners) {
            email(owner.getEmail(), OWNER_SUBJECT, "Hi " + owner.getName() + ",\n\n" + message
                    + "\n\nAddress: " + address + "\n\nIf the address or number is wrong, update it in the app."
                    + "\n\nThe HomeQ team", houseId);
        }
        if (!teamEmail.isBlank()) {
            String ownerList = String.join("\n", owners.stream()
                    .map(owner -> owner.getName() + " " + owner.getSurname() + " <" + owner.getEmail() + ">")
                    .toList());
            email(teamEmail, TEAM_SUBJECT + house.getName(), "House: " + house.getName() + "\nHouse id: "
                    + houseId + "\nAddress: " + address + "\nContact number: " + house.getContactNumber()
                    + "\nOwners:\n" + ownerList, houseId);
        }
    }

    private void email(String to, String subject, String body, UUID houseId) {
        try {
            emailService.sendEmail(EmailMessageModelImmtbl.builder().addTo(to).subject(subject).body(body).build());
        } catch (RuntimeException e) {
            log.error("Could not email the installation notice for house {}", houseId, e);
        }
    }
}
