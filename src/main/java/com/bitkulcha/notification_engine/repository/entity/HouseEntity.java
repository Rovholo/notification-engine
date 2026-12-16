package com.bitkulcha.notification_engine.repository.entity;

import com.bitkulcha.notification_engine.domain.enums.HouseFeatureEnum;
import com.github.f4b6a3.uuid.UuidCreator;
import jakarta.persistence.CascadeType;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.EnumType;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.MapKeyEnumerated;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.FetchType;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.annotation.LastModifiedBy;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "houses")
@EntityListeners(AuditingEntityListener.class)
public class HouseEntity {

    @Id
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "id", length = 36, nullable = false, updatable = false)
    private UUID id = UuidCreator.getTimeOrderedEpoch();

    @Column(nullable = false)
    private String name;

    @LastModifiedBy
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "updated_by", length = 36)
    private UUID updatedBy;

    @ManyToMany
    @JoinTable(name = "house_owners",
            joinColumns = @JoinColumn(name = "house_id"),
            inverseJoinColumns = @JoinColumn(name = "user_id"))
    private Set<UserEntity> owners = new HashSet<>();

    @ManyToMany
    @JoinTable(name = "house_residents",
            joinColumns = @JoinColumn(name = "house_id"),
            inverseJoinColumns = @JoinColumn(name = "user_id"))
    private Set<UserEntity> residents = new HashSet<>();

    @OneToMany(mappedBy = "house", cascade = CascadeType.ALL, orphanRemoval = true)
    private Set<DeviceEntity> devices = new HashSet<>();

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "broker_id")
    private BrokerEntity broker;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pending_broker_id")
    private BrokerEntity pendingBroker;

    @Column(name = "home_assistant_allowed", nullable = false)
    private boolean homeAssistantAllowed = true;

    @ElementCollection
    @CollectionTable(name = "house_features", joinColumns = @JoinColumn(name = "house_id"))
    @MapKeyColumn(name = "feature", length = 40)
    @MapKeyEnumerated(EnumType.STRING)
    @Column(name = "enabled", nullable = false)
    private Map<HouseFeatureEnum, Boolean> features = new EnumMap<>(HouseFeatureEnum.class);

    @Column(name = "max_devices")
    private Integer maxDevices;

    @Column(name = "max_residents")
    private Integer maxResidents;

    @Column(name = "suspended_at")
    private Instant suspendedAt;

    @Column(name = "suspension_message", length = 500)
    private String suspensionMessage;

    @Column(name = "payment_notice_at")
    private Instant paymentNoticeAt;

    @Column(name = "payment_notice_message", length = 500)
    private String paymentNoticeMessage;

    public boolean isEnabled(HouseFeatureEnum feature) {
        return features.getOrDefault(feature, feature.isEnabledByDefault());
    }

    /** The device and every other channel on the same board. */
    public List<DeviceEntity> boardOf(DeviceEntity device) {
        UUID board = device.boardKey();
        return devices.stream().filter(d -> d.boardKey().equals(board)).toList();
    }
}
