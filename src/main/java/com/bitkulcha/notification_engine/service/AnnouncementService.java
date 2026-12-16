package com.bitkulcha.notification_engine.service;

import com.bitkulcha.notification_engine.domain.model.AnnouncementModel;
import com.bitkulcha.notification_engine.domain.model.AnnouncementModelImmtbl;
import com.bitkulcha.notification_engine.repository.AnnouncementRepository;
import com.bitkulcha.notification_engine.repository.entity.AnnouncementEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

/** The one message every app shows on its home screen, for outages and broker moves. */
@Service
public class AnnouncementService {

    private final AnnouncementRepository announcementRepository;

    public AnnouncementService(AnnouncementRepository announcementRepository) {
        this.announcementRepository = announcementRepository;
    }

    @Transactional(readOnly = true)
    public Optional<AnnouncementModel> current() {
        return announcementRepository.findFirstByOrderByCreatedAtDesc().map(AnnouncementService::toModel);
    }

    /** Replaces the current message. A new id makes apps show it again even if someone closed the last one. */
    @Transactional
    public AnnouncementModel set(String message) {
        announcementRepository.deleteAllInBatch();
        AnnouncementEntity announcement = new AnnouncementEntity();
        announcement.setMessage(message.strip());
        announcement.setCreatedAt(Instant.now());
        return toModel(announcementRepository.save(announcement));
    }

    @Transactional
    public void clear() {
        announcementRepository.deleteAllInBatch();
    }

    private static AnnouncementModel toModel(AnnouncementEntity announcement) {
        return AnnouncementModelImmtbl.builder()
                .id(announcement.getId())
                .message(announcement.getMessage())
                .createdAt(announcement.getCreatedAt())
                .build();
    }
}
