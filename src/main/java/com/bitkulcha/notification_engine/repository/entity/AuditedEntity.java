package com.bitkulcha.notification_engine.repository.entity;

import com.bitkulcha.notification_engine.security.SecurityAuditorAware;
import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import lombok.Getter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * Who last changed a row and when, stamped on every insert and update. updated_by is the signed-in user, so an
 * admin's change shows the admin; it is empty for changes the service makes itself, such as monthly invoicing or a
 * device reporting in, rather than left on whoever changed it before.
 */
@Getter
@MappedSuperclass
public abstract class AuditedEntity {

    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "updated_by", length = 36)
    private UUID updatedBy;

    @Column(name = "updated_at")
    private Instant updatedAt = Instant.now();

    /** Marks the row as changed when only one of its join tables changed, which wouldn't update it otherwise. */
    public void touch() {
        updatedAt = Instant.now();
    }

    @PrePersist
    @PreUpdate
    void stamp() {
        updatedAt = Instant.now();
        updatedBy = SecurityAuditorAware.currentUserId().orElse(null);
    }
}
