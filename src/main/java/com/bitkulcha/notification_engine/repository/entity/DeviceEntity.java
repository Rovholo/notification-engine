package com.bitkulcha.notification_engine.repository.entity;

import com.bitkulcha.notification_engine.domain.enums.DeviceConnectionEnum;
import com.bitkulcha.notification_engine.domain.enums.DeviceSetupStatusEnum;
import com.bitkulcha.notification_engine.domain.enums.DeviceTypeEnum;
import com.github.f4b6a3.uuid.UuidCreator;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.annotation.LastModifiedBy;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "devices")
@EntityListeners(AuditingEntityListener.class)
public class DeviceEntity {

    @Id
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "id", length = 36, nullable = false, updatable = false)
    private UUID id = UuidCreator.getTimeOrderedEpoch();

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "house_id", nullable = false)
    private HouseEntity house;

    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private DeviceTypeEnum type;

    @Column(length = 50)
    private String status;

    @Enumerated(EnumType.STRING)
    @Column(name = "setup_status", nullable = false, length = 20)
    private DeviceSetupStatusEnum setupStatus = DeviceSetupStatusEnum.ADDED;

    @Column(length = 64)
    private String secret;

    @Column(name = "pending_secret", length = 64)
    private String pendingSecret;

    @Column(name = "rotate_again", nullable = false)
    private boolean rotateAgain;

    @Column(name = "broker_change_pending", nullable = false)
    private boolean brokerChangePending;

    @Column(name = "home_assistant_change_pending", nullable = false)
    private boolean homeAssistantChangePending;

    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "hardware_id", length = 36)
    private UUID hardwareId;

    @Column
    private Integer channel;

    @Column(name = "board_id", length = 64)
    private String boardId;

    @Column(name = "notify_status")
    private Boolean notifyStatus;

    @Column(name = "notify_connection")
    private Boolean notifyConnection;

    @Enumerated(EnumType.STRING)
    @Column(name = "connection", length = 10)
    private DeviceConnectionEnum connection;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "last_seen_at")
    private Instant lastSeenAt;

    @LastModifiedBy
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "updated_by", length = 36)
    private UUID updatedBy;

    /** The id shared by every channel of a board: the first channel's id, or the device's own for one channel. */
    public UUID boardKey() {
        return hardwareId != null ? hardwareId : id;
    }
}
