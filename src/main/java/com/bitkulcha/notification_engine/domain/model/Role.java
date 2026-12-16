package com.bitkulcha.notification_engine.domain.model;

public enum Role {
    ADMIN,
    /** Everything an admin can do, and the only one who can make or unmake admins and super users. */
    SUPER_USER
}
