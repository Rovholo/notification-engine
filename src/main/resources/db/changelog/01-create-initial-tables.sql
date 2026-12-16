--liquibase formatted sql

--changeset brendan:001-create-users
CREATE TABLE users (
    id         VARCHAR(36) NOT NULL,
    name       VARCHAR(65)  NOT NULL,
    surname    VARCHAR(256) NOT NULL,
    email      VARCHAR(255) NOT NULL,
    cell       VARCHAR(20),
    updated_by VARCHAR(36) NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT uk_users_email UNIQUE (email),
    CONSTRAINT fk_users_updated_by FOREIGN KEY (updated_by) REFERENCES users (id) ON DELETE SET NULL
);

--changeset brendan:002-create-credential
CREATE TABLE credential (
    id                    VARCHAR(36) NOT NULL,
    username              VARCHAR(65) NOT NULL,
    password              VARCHAR(65) NOT NULL,
    user_id               VARCHAR(36) NOT NULL,
    failed_login_attempts INT NOT NULL DEFAULT 0,
    locked_until          TIMESTAMP(6) NULL,
    updated_by            VARCHAR(36) NULL,
    created_at            TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at            TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT uk_credential_username UNIQUE (username),
    CONSTRAINT uk_credential_user UNIQUE (user_id),
    CONSTRAINT fk_credential_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_credential_updated_by FOREIGN KEY (updated_by) REFERENCES users (id) ON DELETE SET NULL
);

--changeset brendan:003-create-user-firebase-auth
CREATE TABLE user_firebase_auth (
    id             VARCHAR(36) NOT NULL,
    user_id        VARCHAR(36) NOT NULL,
    firebase_uid   VARCHAR(128) NOT NULL,
    firebase_email VARCHAR(255),
    created_at     TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at     TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT uk_firebase_uid UNIQUE (firebase_uid),
    CONSTRAINT uk_firebase_user UNIQUE (user_id),
    CONSTRAINT fk_firebase_user FOREIGN KEY (user_id) REFERENCES users (id)
);

--changeset brendan:004-create-houses
CREATE TABLE houses (
    id         VARCHAR(36) NOT NULL,
    name       VARCHAR(255) NOT NULL,
    updated_by VARCHAR(36) NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_houses_updated_by FOREIGN KEY (updated_by) REFERENCES users (id) ON DELETE SET NULL
);

CREATE TABLE house_owners (
    house_id VARCHAR(36) NOT NULL,
    user_id  VARCHAR(36) NOT NULL,
    PRIMARY KEY (house_id, user_id),
    CONSTRAINT fk_house_owners_house FOREIGN KEY (house_id) REFERENCES houses (id) ON DELETE CASCADE,
    CONSTRAINT fk_house_owners_user  FOREIGN KEY (user_id)  REFERENCES users (id)  ON DELETE CASCADE
);

CREATE TABLE house_residents (
    house_id VARCHAR(36) NOT NULL,
    user_id  VARCHAR(36) NOT NULL,
    PRIMARY KEY (house_id, user_id),
    CONSTRAINT fk_house_residents_house FOREIGN KEY (house_id) REFERENCES houses (id) ON DELETE CASCADE,
    CONSTRAINT fk_house_residents_user  FOREIGN KEY (user_id)  REFERENCES users (id)  ON DELETE CASCADE
);

CREATE TABLE devices (
    id         VARCHAR(36) NOT NULL,
    house_id   VARCHAR(36) NOT NULL,
    name       VARCHAR(255) NOT NULL,
    type       VARCHAR(50)  NOT NULL,
    status     VARCHAR(50),
    updated_by VARCHAR(36) NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_devices_house FOREIGN KEY (house_id) REFERENCES houses (id) ON DELETE CASCADE,
    CONSTRAINT fk_devices_updated_by FOREIGN KEY (updated_by) REFERENCES users (id) ON DELETE SET NULL
);

--rollback DROP TABLE devices;
--rollback DROP TABLE house_residents;
--rollback DROP TABLE house_owners;
--rollback DROP TABLE houses;

--changeset brendan:005-create-brokers
CREATE TABLE brokers (
    id         VARCHAR(36) NOT NULL,
    name       VARCHAR(255) NOT NULL,
    username   VARCHAR(65)  NOT NULL,
    password   VARCHAR(65)  NOT NULL,
    server     VARCHAR(255) NOT NULL,
    secure     BOOLEAN      NOT NULL,
    updated_by VARCHAR(36) NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_brokers_updated_by FOREIGN KEY (updated_by) REFERENCES users (id) ON DELETE SET NULL
);

CREATE INDEX idx_brokers_name ON brokers (name);

--rollback DROP TABLE brokers;

--changeset brendan:006-create-refresh-token
CREATE TABLE refresh_token (
    id         VARCHAR(36) NOT NULL,
    user_id    VARCHAR(36) NOT NULL,
    token_hash VARCHAR(64) NOT NULL,
    expires_at TIMESTAMP(6) NOT NULL,
    revoked_at TIMESTAMP(6) NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT uk_refresh_token_hash UNIQUE (token_hash),
    CONSTRAINT fk_refresh_token_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
);

--rollback DROP TABLE refresh_token;

--changeset brendan:007-create-password-reset-code
CREATE TABLE password_reset_code (
    id         VARCHAR(36) NOT NULL,
    user_id    VARCHAR(36) NOT NULL,
    code_hash  VARCHAR(65) NOT NULL,
    attempts   INT NOT NULL DEFAULT 0,
    expires_at TIMESTAMP(6) NOT NULL,
    used_at    TIMESTAMP(6) NULL,
    created_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_password_reset_code_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
);

--rollback DROP TABLE password_reset_code;

--changeset brendan:008-create-user-role
CREATE TABLE user_role (
                           user_id VARCHAR(36) NOT NULL,
                           role    VARCHAR(32) NOT NULL,
                           PRIMARY KEY (user_id, role),
                           CONSTRAINT fk_user_role_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
);

--rollback DROP TABLE user_role;

--changeset brendan:009-add-device-setup-status
-- The default only fills in existing devices, which are already set up. New devices are created as ADDED by the app.
ALTER TABLE devices ADD COLUMN setup_status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE';

--rollback ALTER TABLE devices DROP COLUMN setup_status;

--changeset brendan:010-add-device-secret
ALTER TABLE devices ADD COLUMN secret VARCHAR(64);

--rollback ALTER TABLE devices DROP COLUMN secret;

--changeset brendan:011-add-device-hardware
-- hardware_id groups the channels of one board and is the id of its first channel; NULL for single channel devices.
ALTER TABLE devices ADD COLUMN hardware_id VARCHAR(36);
ALTER TABLE devices ADD COLUMN channel INTEGER;
ALTER TABLE devices ADD COLUMN board_id VARCHAR(32);

--rollback ALTER TABLE devices DROP COLUMN board_id;
--rollback ALTER TABLE devices DROP COLUMN channel;
--rollback ALTER TABLE devices DROP COLUMN hardware_id;

--changeset brendan:012-add-device-notifications
-- NULL means the default for the device type: on for doors and sensors, off for lights and air cons.
ALTER TABLE devices ADD COLUMN notify_status BOOLEAN;
ALTER TABLE devices ADD COLUMN notify_connection BOOLEAN;

--rollback ALTER TABLE devices DROP COLUMN notify_connection;
--rollback ALTER TABLE devices DROP COLUMN notify_status;

--changeset brendan:013-widen-device-board-id
-- Shelly devices on stock firmware are known by their Shelly id, as shelly:<id>, which is longer than a MAC address.
ALTER TABLE devices ALTER COLUMN board_id SET DATA TYPE VARCHAR(64);

--rollback ALTER TABLE devices ALTER COLUMN board_id SET DATA TYPE VARCHAR(32);

--changeset brendan:014-add-refresh-token-replaced-by
-- The token a refresh rotated this one into, so a retry right after a lost response can be told apart from reuse.
ALTER TABLE refresh_token ADD COLUMN replaced_by_id VARCHAR(36);
CREATE INDEX idx_refresh_token_expires_at ON refresh_token (expires_at);

--rollback DROP INDEX idx_refresh_token_expires_at;
--rollback ALTER TABLE refresh_token DROP COLUMN replaced_by_id;

--changeset brendan:015-add-device-connection
-- Whether the device is reachable, kept apart from status so an offline device still has its last known position.
-- NULL means nothing has been heard yet.
ALTER TABLE devices ADD COLUMN connection VARCHAR(10);
ALTER TABLE devices ADD COLUMN last_seen_at TIMESTAMP(6);

--rollback ALTER TABLE devices DROP COLUMN last_seen_at;
--rollback ALTER TABLE devices DROP COLUMN connection;

--changeset brendan:016-add-device-pending-secret
-- The secret a board is moving to after someone left the house. Kept until a member's app confirms the board has it.
-- rotate_again asks for one more rotation once that is confirmed, when someone else left before it was delivered.
ALTER TABLE devices ADD COLUMN pending_secret VARCHAR(64);
ALTER TABLE devices ADD COLUMN rotate_again BOOLEAN DEFAULT FALSE NOT NULL;

--rollback ALTER TABLE devices DROP COLUMN rotate_again;
--rollback ALTER TABLE devices DROP COLUMN pending_secret;

--changeset brendan:017-add-house-broker
-- The broker a house's devices and apps use; NULL means the default broker. pending_broker_id is the broker the house
-- is moving to. A member's app on the local network moves each device and clears its broker_change_pending, and the
-- house switches once no device is left waiting.
ALTER TABLE houses ADD COLUMN broker_id VARCHAR(36);
ALTER TABLE houses ADD COLUMN pending_broker_id VARCHAR(36);
ALTER TABLE houses ADD CONSTRAINT fk_houses_broker FOREIGN KEY (broker_id) REFERENCES brokers (id);
ALTER TABLE houses ADD CONSTRAINT fk_houses_pending_broker FOREIGN KEY (pending_broker_id) REFERENCES brokers (id);
ALTER TABLE devices ADD COLUMN broker_change_pending BOOLEAN DEFAULT FALSE NOT NULL;

--rollback ALTER TABLE devices DROP COLUMN broker_change_pending;
--rollback ALTER TABLE houses DROP CONSTRAINT fk_houses_pending_broker;
--rollback ALTER TABLE houses DROP CONSTRAINT fk_houses_broker;
--rollback ALTER TABLE houses DROP COLUMN pending_broker_id;
--rollback ALTER TABLE houses DROP COLUMN broker_id;

--changeset brendan:018-add-home-assistant-switch
-- Whether a house's boards may connect to Home Assistant on the local network. An admin turns it off or on, then a
-- member's app on the local network switches each board and clears its home_assistant_change_pending.
ALTER TABLE houses ADD COLUMN home_assistant_allowed BOOLEAN DEFAULT TRUE NOT NULL;
ALTER TABLE devices ADD COLUMN home_assistant_change_pending BOOLEAN DEFAULT FALSE NOT NULL;

--rollback ALTER TABLE devices DROP COLUMN home_assistant_change_pending;
--rollback ALTER TABLE houses DROP COLUMN home_assistant_allowed;

--changeset brendan:019-add-house-features-limits-announcements
-- house_features holds only the features an admin set for a house; the rest use their default. max_devices and
-- max_residents override the service's default limits for one house when set. announcements holds the message every
-- app shows, at most one at a time.
CREATE TABLE house_features (
    house_id VARCHAR(36) NOT NULL,
    feature VARCHAR(40) NOT NULL,
    enabled BOOLEAN NOT NULL,
    PRIMARY KEY (house_id, feature),
    CONSTRAINT fk_house_features_house FOREIGN KEY (house_id) REFERENCES houses (id) ON DELETE CASCADE
);
ALTER TABLE houses ADD COLUMN max_devices INTEGER;
ALTER TABLE houses ADD COLUMN max_residents INTEGER;
CREATE TABLE announcements (
    id VARCHAR(36) NOT NULL PRIMARY KEY,
    message VARCHAR(500) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

--rollback DROP TABLE announcements;
--rollback ALTER TABLE houses DROP COLUMN max_residents;
--rollback ALTER TABLE houses DROP COLUMN max_devices;
--rollback DROP TABLE house_features;

--changeset brendan:020-add-house-suspension
-- A suspended house keeps its devices and members but its apps can only see it and leave it: the server stops its
-- notifications and stops handing out its device secrets and broker login until an admin lifts the suspension.
ALTER TABLE houses ADD COLUMN suspended_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE houses ADD COLUMN suspension_message VARCHAR(500);

--rollback ALTER TABLE houses DROP COLUMN suspension_message;
--rollback ALTER TABLE houses DROP COLUMN suspended_at;

--changeset brendan:021-add-house-payment-notice
-- A payment reminder an admin sent to a house's owners. Kept until the admin clears it, so the app keeps showing it
-- to owners who turned push notifications off.
ALTER TABLE houses ADD COLUMN payment_notice_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE houses ADD COLUMN payment_notice_message VARCHAR(500);

--rollback ALTER TABLE houses DROP COLUMN payment_notice_message;
--rollback ALTER TABLE houses DROP COLUMN payment_notice_at;

--changeset brendan:022-add-user-disabled
-- An admin disabled the account: it can't log in or refresh its tokens until an admin enables it again.
ALTER TABLE users ADD COLUMN disabled_at TIMESTAMP WITH TIME ZONE;

--rollback ALTER TABLE users DROP COLUMN disabled_at;
