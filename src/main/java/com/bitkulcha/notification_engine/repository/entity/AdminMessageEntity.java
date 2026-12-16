package com.bitkulcha.notification_engine.repository.entity;

import com.bitkulcha.notification_engine.domain.enums.MessageChannelEnum;
import com.bitkulcha.notification_engine.domain.enums.MessageTargetEnum;
import com.github.f4b6a3.uuid.UuidCreator;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "admin_messages")
public class AdminMessageEntity extends AuditedEntity {

    @Id
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "id", length = 36, nullable = false, updatable = false)
    private UUID id = UuidCreator.getTimeOrderedEpoch();

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10, updatable = false)
    private MessageChannelEnum channel;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20, updatable = false)
    private MessageTargetEnum target;

    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "target_user_id", length = 36, updatable = false)
    private UUID targetUserId;

    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "target_house_id", length = 36, updatable = false)
    private UUID targetHouseId;

    @Column(nullable = false, length = 100, updatable = false)
    private String title;

    @Column(nullable = false, length = 1000, updatable = false)
    private String body;

    @Column(nullable = false, updatable = false)
    private int recipients;

    @Column(nullable = false, updatable = false)
    private int failed;

    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "sent_by", length = 36, updatable = false)
    private UUID sentBy;

    @Column(name = "sent_at", nullable = false, updatable = false)
    private Instant sentAt;
}
