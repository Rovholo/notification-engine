package com.bitkulcha.notification_engine.service;

import com.bitkulcha.notification_engine.domain.mapper.EntityModelMapper;
import com.bitkulcha.notification_engine.domain.model.HouseModel;
import com.bitkulcha.notification_engine.domain.model.NotificationImmtbl;
import com.bitkulcha.notification_engine.domain.model.PushMessageModelImmtbl;
import com.bitkulcha.notification_engine.exception.HouseNotFoundException;
import com.bitkulcha.notification_engine.repository.HouseRepository;
import com.bitkulcha.notification_engine.repository.entity.HouseEntity;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Tells a house's owners their payment is overdue: a push now, and a notice the app keeps showing until an admin
 * clears it, for owners who turned pushes off.
 */
@Slf4j
@Service
public class PaymentNoticeService {

    static final String DEFAULT_MESSAGE =
            "Your HomeQ payment is overdue. Some features may be restricted in the app until it is paid.";
    static final String TITLE = "HomeQ payment overdue";
    static final String COLLAPSE_SUFFIX = "-payment";

    private final HouseRepository houseRepository;
    private final FirebaseService firebaseService;

    public PaymentNoticeService(HouseRepository houseRepository, FirebaseService firebaseService) {
        this.houseRepository = houseRepository;
        this.firebaseService = firebaseService;
    }

    /** Sending it again updates the message and pushes it again. */
    @Transactional
    public HouseModel send(UUID houseId, String message) {
        HouseEntity house = findHouse(houseId);
        String text = message == null || message.isBlank() ? DEFAULT_MESSAGE : message.strip();
        house.setPaymentNoticeAt(Instant.now());
        house.setPaymentNoticeMessage(text);
        List<String> owners = house.getOwners().stream().map(owner -> owner.getId().toString()).toList();
        try {
            firebaseService.sendMessage(owners, PushMessageModelImmtbl.builder()
                    .topic(house.getId().toString())
                    .collapseKey(house.getId() + COLLAPSE_SUFFIX)
                    .notification(NotificationImmtbl.builder().title(TITLE).body(text).build())
                    .build());
        } catch (RuntimeException e) {
            log.error("Could not push the payment notice for house {}; the app still shows it", houseId, e);
        }
        return EntityModelMapper.toModel(house);
    }

    @Transactional
    public HouseModel clear(UUID houseId) {
        HouseEntity house = findHouse(houseId);
        house.setPaymentNoticeAt(null);
        house.setPaymentNoticeMessage(null);
        return EntityModelMapper.toModel(house);
    }

    private HouseEntity findHouse(UUID houseId) {
        return houseRepository.findById(houseId).orElseThrow(() -> new HouseNotFoundException("No such house"));
    }
}
