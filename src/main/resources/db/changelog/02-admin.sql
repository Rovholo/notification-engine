--liquibase formatted sql

-- Changes for the admin backend: Home Assistant switch, house features, limits, suspension, payment notices, disabled
-- accounts, billing, promotions and waivers, who-last-updated columns, and house addresses with installations.
-- 018 to 022 ran from 01-create-initial-tables.sql before they were moved here, so they keep that file as their
-- logicalFilePath; changing it would make Liquibase run them again on databases that already have them.

--changeset brendan:018-add-home-assistant-switch logicalFilePath:db/changelog/01-create-initial-tables.sql
-- Whether a house's boards may connect to Home Assistant on the local network. An admin turns it off or on, then a
-- member's app on the local network switches each board and clears its home_assistant_change_pending.
ALTER TABLE houses ADD COLUMN home_assistant_allowed BOOLEAN DEFAULT TRUE NOT NULL;
ALTER TABLE devices ADD COLUMN home_assistant_change_pending BOOLEAN DEFAULT FALSE NOT NULL;

--rollback ALTER TABLE devices DROP COLUMN home_assistant_change_pending;
--rollback ALTER TABLE houses DROP COLUMN home_assistant_allowed;

--changeset brendan:019-add-house-features-limits-announcements logicalFilePath:db/changelog/01-create-initial-tables.sql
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

--changeset brendan:020-add-house-suspension logicalFilePath:db/changelog/01-create-initial-tables.sql
-- A suspended house keeps its devices and members but its apps can only see it and leave it: the server stops its
-- notifications and stops handing out its device secrets and broker login until an admin lifts the suspension.
ALTER TABLE houses ADD COLUMN suspended_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE houses ADD COLUMN suspension_message VARCHAR(500);

--rollback ALTER TABLE houses DROP COLUMN suspension_message;
--rollback ALTER TABLE houses DROP COLUMN suspended_at;

--changeset brendan:021-add-house-payment-notice logicalFilePath:db/changelog/01-create-initial-tables.sql
-- A payment reminder an admin sent to a house's owners. Kept until the admin clears it, so the app keeps showing it
-- to owners who turned push notifications off.
ALTER TABLE houses ADD COLUMN payment_notice_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE houses ADD COLUMN payment_notice_message VARCHAR(500);

--rollback ALTER TABLE houses DROP COLUMN payment_notice_message;
--rollback ALTER TABLE houses DROP COLUMN payment_notice_at;

--changeset brendan:022-add-user-disabled logicalFilePath:db/changelog/01-create-initial-tables.sql
-- An admin disabled the account: it can't log in or refresh its tokens until an admin enables it again.
ALTER TABLE users ADD COLUMN disabled_at TIMESTAMP WITH TIME ZONE;

--rollback ALTER TABLE users DROP COLUMN disabled_at;

--changeset brendan:023-add-billing
-- Billing for houses paid by bank transfer. Each house has at most one account, whose number customers use as their
-- payment reference. house_id has no foreign key, so an account and its invoices outlive a deleted house; house_name
-- keeps what it was called. Money is in cents. An invoice's paid_cents is how much of the account's payments, applied
-- to the oldest invoices first, covers it.
CREATE SEQUENCE billing_account_number_seq START WITH 1;
CREATE SEQUENCE invoice_number_seq START WITH 1;
CREATE TABLE billing_plans (
    id VARCHAR(36) NOT NULL PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    monthly_amount_cents BIGINT NOT NULL,
    active BOOLEAN DEFAULT TRUE NOT NULL,
    CONSTRAINT uq_billing_plans_name UNIQUE (name)
);
CREATE TABLE billing_accounts (
    id VARCHAR(36) NOT NULL PRIMARY KEY,
    account_number VARCHAR(20) NOT NULL,
    house_id VARCHAR(36) NOT NULL,
    house_name VARCHAR(255) NOT NULL,
    plan_id VARCHAR(36) NOT NULL,
    status VARCHAR(20) NOT NULL,
    opened_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_billing_accounts_number UNIQUE (account_number),
    CONSTRAINT uq_billing_accounts_house UNIQUE (house_id),
    CONSTRAINT fk_billing_accounts_plan FOREIGN KEY (plan_id) REFERENCES billing_plans (id)
);
CREATE TABLE invoices (
    id VARCHAR(36) NOT NULL PRIMARY KEY,
    account_id VARCHAR(36) NOT NULL,
    number VARCHAR(20) NOT NULL,
    period VARCHAR(7) NOT NULL,
    plan_name VARCHAR(100) NOT NULL,
    amount_cents BIGINT NOT NULL,
    paid_cents BIGINT DEFAULT 0 NOT NULL,
    issued_on DATE NOT NULL,
    due_on DATE NOT NULL,
    status VARCHAR(20) NOT NULL,
    CONSTRAINT uq_invoices_number UNIQUE (number),
    CONSTRAINT uq_invoices_account_period UNIQUE (account_id, period),
    CONSTRAINT fk_invoices_account FOREIGN KEY (account_id) REFERENCES billing_accounts (id)
);
CREATE TABLE payments (
    id VARCHAR(36) NOT NULL PRIMARY KEY,
    account_id VARCHAR(36) NOT NULL,
    amount_cents BIGINT NOT NULL,
    received_on DATE NOT NULL,
    source VARCHAR(20) NOT NULL,
    reference VARCHAR(255),
    note VARCHAR(500),
    recorded_by VARCHAR(36),
    recorded_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_payments_account FOREIGN KEY (account_id) REFERENCES billing_accounts (id)
);
CREATE INDEX ix_invoices_account ON invoices (account_id);
CREATE INDEX ix_payments_account ON payments (account_id);

--rollback DROP INDEX ix_payments_account;
--rollback DROP INDEX ix_invoices_account;
--rollback DROP TABLE payments;
--rollback DROP TABLE invoices;
--rollback DROP TABLE billing_accounts;
--rollback DROP TABLE billing_plans;
--rollback DROP SEQUENCE invoice_number_seq;
--rollback DROP SEQUENCE billing_account_number_seq;

--changeset brendan:024-add-bank-statements
-- Bank statement lines an admin uploaded. Only money coming in is kept. fingerprint stops the same line being taken
-- twice when a statement is uploaded again; payment_id is the payment the line became. Proofs of payment aren't
-- uploaded: customers email them, and payments come from these lines or are recorded by hand.
CREATE TABLE bank_statement_imports (
    id VARCHAR(36) NOT NULL PRIMARY KEY,
    file_name VARCHAR(255) NOT NULL,
    uploaded_by VARCHAR(36),
    uploaded_at TIMESTAMP WITH TIME ZONE NOT NULL,
    credits INTEGER NOT NULL,
    matched INTEGER NOT NULL,
    unmatched INTEGER NOT NULL,
    duplicates INTEGER NOT NULL
);
CREATE TABLE bank_statement_lines (
    id VARCHAR(36) NOT NULL PRIMARY KEY,
    import_id VARCHAR(36) NOT NULL,
    line_date DATE NOT NULL,
    amount_cents BIGINT NOT NULL,
    description VARCHAR(500) NOT NULL,
    fingerprint VARCHAR(64) NOT NULL,
    status VARCHAR(20) NOT NULL,
    account_id VARCHAR(36),
    payment_id VARCHAR(36),
    reviewed_by VARCHAR(36),
    reviewed_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_bank_statement_lines_fingerprint UNIQUE (fingerprint),
    CONSTRAINT fk_bank_statement_lines_import FOREIGN KEY (import_id) REFERENCES bank_statement_imports (id),
    CONSTRAINT fk_bank_statement_lines_account FOREIGN KEY (account_id) REFERENCES billing_accounts (id),
    CONSTRAINT fk_bank_statement_lines_payment FOREIGN KEY (payment_id) REFERENCES payments (id)
);
CREATE INDEX ix_bank_statement_lines_status ON bank_statement_lines (status);

--rollback DROP INDEX ix_bank_statement_lines_status;
--rollback DROP TABLE bank_statement_lines;
--rollback DROP TABLE bank_statement_imports;

--changeset brendan:025-add-promotions-and-waivers
-- Reductions keep the full price on the invoice. A promotion given to an account takes a percentage or a fixed amount
-- off each invoice from its start month until its end month, or until it is ended. A waiver takes an amount off one
-- invoice already sent. Each reduction is an invoice_adjustments row, and adjustment_cents is their total, so an
-- invoice's amount due is amount_cents - adjustment_cents.
CREATE TABLE promotions (
    id VARCHAR(36) NOT NULL PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    kind VARCHAR(20) NOT NULL,
    percent INTEGER,
    amount_cents BIGINT,
    active BOOLEAN DEFAULT TRUE NOT NULL,
    CONSTRAINT uq_promotions_name UNIQUE (name)
);
CREATE TABLE account_promotions (
    id VARCHAR(36) NOT NULL PRIMARY KEY,
    account_id VARCHAR(36) NOT NULL,
    promotion_id VARCHAR(36) NOT NULL,
    starts_period VARCHAR(7) NOT NULL,
    ends_period VARCHAR(7),
    created_by VARCHAR(36),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_account_promotions_account FOREIGN KEY (account_id) REFERENCES billing_accounts (id),
    CONSTRAINT fk_account_promotions_promotion FOREIGN KEY (promotion_id) REFERENCES promotions (id)
);
ALTER TABLE invoices ADD COLUMN adjustment_cents BIGINT DEFAULT 0 NOT NULL;
CREATE TABLE invoice_adjustments (
    id VARCHAR(36) NOT NULL PRIMARY KEY,
    invoice_id VARCHAR(36) NOT NULL,
    kind VARCHAR(20) NOT NULL,
    description VARCHAR(255) NOT NULL,
    amount_cents BIGINT NOT NULL,
    applied_on DATE NOT NULL,
    account_promotion_id VARCHAR(36),
    created_by VARCHAR(36),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_invoice_adjustments_invoice FOREIGN KEY (invoice_id) REFERENCES invoices (id),
    CONSTRAINT fk_invoice_adjustments_account_promotion FOREIGN KEY (account_promotion_id)
        REFERENCES account_promotions (id)
);
CREATE INDEX ix_account_promotions_account ON account_promotions (account_id);
CREATE INDEX ix_invoice_adjustments_invoice ON invoice_adjustments (invoice_id);

--rollback DROP INDEX ix_invoice_adjustments_invoice;
--rollback DROP INDEX ix_account_promotions_account;
--rollback DROP TABLE invoice_adjustments;
--rollback ALTER TABLE invoices DROP COLUMN adjustment_cents;
--rollback DROP TABLE account_promotions;
--rollback DROP TABLE promotions;

--changeset brendan:026-add-updated-by-everywhere
-- Every table the service changes records who changed a row last and when. updated_by is the signed-in user, or empty
-- for changes the service makes itself. Join tables (house owners and residents, user roles, house features) are
-- recorded on the house or user they belong to. Sign-in tokens and reset codes aren't: they are never edited, and
-- already have their own times. The older updated_at columns now keep their time zone.
ALTER TABLE users ALTER COLUMN updated_at TYPE TIMESTAMP WITH TIME ZONE;
ALTER TABLE credential ALTER COLUMN updated_at TYPE TIMESTAMP WITH TIME ZONE;
ALTER TABLE user_firebase_auth ALTER COLUMN updated_at TYPE TIMESTAMP WITH TIME ZONE;
ALTER TABLE houses ALTER COLUMN updated_at TYPE TIMESTAMP WITH TIME ZONE;
ALTER TABLE devices ALTER COLUMN updated_at TYPE TIMESTAMP WITH TIME ZONE;
ALTER TABLE brokers ALTER COLUMN updated_at TYPE TIMESTAMP WITH TIME ZONE;
ALTER TABLE user_firebase_auth ADD COLUMN updated_by VARCHAR(36);
ALTER TABLE announcements ADD COLUMN updated_by VARCHAR(36);
ALTER TABLE announcements ADD COLUMN updated_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE billing_plans ADD COLUMN updated_by VARCHAR(36);
ALTER TABLE billing_plans ADD COLUMN updated_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE billing_accounts ADD COLUMN updated_by VARCHAR(36);
ALTER TABLE billing_accounts ADD COLUMN updated_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE invoices ADD COLUMN updated_by VARCHAR(36);
ALTER TABLE invoices ADD COLUMN updated_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE payments ADD COLUMN updated_by VARCHAR(36);
ALTER TABLE payments ADD COLUMN updated_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE bank_statement_imports ADD COLUMN updated_by VARCHAR(36);
ALTER TABLE bank_statement_imports ADD COLUMN updated_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE bank_statement_lines ADD COLUMN updated_by VARCHAR(36);
ALTER TABLE bank_statement_lines ADD COLUMN updated_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE promotions ADD COLUMN updated_by VARCHAR(36);
ALTER TABLE promotions ADD COLUMN updated_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE account_promotions ADD COLUMN updated_by VARCHAR(36);
ALTER TABLE account_promotions ADD COLUMN updated_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE invoice_adjustments ADD COLUMN updated_by VARCHAR(36);
ALTER TABLE invoice_adjustments ADD COLUMN updated_at TIMESTAMP WITH TIME ZONE;

--rollback ALTER TABLE invoice_adjustments DROP COLUMN updated_at;
--rollback ALTER TABLE invoice_adjustments DROP COLUMN updated_by;
--rollback ALTER TABLE account_promotions DROP COLUMN updated_at;
--rollback ALTER TABLE account_promotions DROP COLUMN updated_by;
--rollback ALTER TABLE promotions DROP COLUMN updated_at;
--rollback ALTER TABLE promotions DROP COLUMN updated_by;
--rollback ALTER TABLE bank_statement_lines DROP COLUMN updated_at;
--rollback ALTER TABLE bank_statement_lines DROP COLUMN updated_by;
--rollback ALTER TABLE bank_statement_imports DROP COLUMN updated_at;
--rollback ALTER TABLE bank_statement_imports DROP COLUMN updated_by;
--rollback ALTER TABLE payments DROP COLUMN updated_at;
--rollback ALTER TABLE payments DROP COLUMN updated_by;
--rollback ALTER TABLE invoices DROP COLUMN updated_at;
--rollback ALTER TABLE invoices DROP COLUMN updated_by;
--rollback ALTER TABLE billing_accounts DROP COLUMN updated_at;
--rollback ALTER TABLE billing_accounts DROP COLUMN updated_by;
--rollback ALTER TABLE billing_plans DROP COLUMN updated_at;
--rollback ALTER TABLE billing_plans DROP COLUMN updated_by;
--rollback ALTER TABLE announcements DROP COLUMN updated_at;
--rollback ALTER TABLE announcements DROP COLUMN updated_by;
--rollback ALTER TABLE user_firebase_auth DROP COLUMN updated_by;
--rollback ALTER TABLE brokers ALTER COLUMN updated_at TYPE TIMESTAMP;
--rollback ALTER TABLE devices ALTER COLUMN updated_at TYPE TIMESTAMP;
--rollback ALTER TABLE houses ALTER COLUMN updated_at TYPE TIMESTAMP;
--rollback ALTER TABLE user_firebase_auth ALTER COLUMN updated_at TYPE TIMESTAMP;
--rollback ALTER TABLE credential ALTER COLUMN updated_at TYPE TIMESTAMP;
--rollback ALTER TABLE users ALTER COLUMN updated_at TYPE TIMESTAMP;

--changeset brendan:027-add-house-address-and-installation
-- New houses need an address and a contact number so a technician can arrange installing their devices. Houses made
-- before this have neither; their owners are asked for them in the app. installation_status tracks the visit:
-- REQUESTED when the house is made, then SCHEDULED and INSTALLED as the team updates it. Houses made before this are
-- already installed.
ALTER TABLE houses ADD COLUMN address_line1 VARCHAR(255);
ALTER TABLE houses ADD COLUMN address_line2 VARCHAR(255);
ALTER TABLE houses ADD COLUMN suburb VARCHAR(100);
ALTER TABLE houses ADD COLUMN city VARCHAR(100);
ALTER TABLE houses ADD COLUMN postal_code VARCHAR(10);
ALTER TABLE houses ADD COLUMN contact_number VARCHAR(20);
ALTER TABLE houses ADD COLUMN installation_status VARCHAR(20) DEFAULT 'REQUESTED' NOT NULL;
ALTER TABLE houses ADD COLUMN installation_scheduled_for DATE;
ALTER TABLE houses ADD COLUMN installation_note VARCHAR(500);
UPDATE houses SET installation_status = 'INSTALLED';

--rollback ALTER TABLE houses DROP COLUMN installation_note;
--rollback ALTER TABLE houses DROP COLUMN installation_scheduled_for;
--rollback ALTER TABLE houses DROP COLUMN installation_status;
--rollback ALTER TABLE houses DROP COLUMN contact_number;
--rollback ALTER TABLE houses DROP COLUMN postal_code;
--rollback ALTER TABLE houses DROP COLUMN city;
--rollback ALTER TABLE houses DROP COLUMN suburb;
--rollback ALTER TABLE houses DROP COLUMN address_line2;
--rollback ALTER TABLE houses DROP COLUMN address_line1;

--changeset brendan:028-add-promotion-and-waiver-approval
-- Discounts need a super user. A promotion given to an account by an admin waits as PENDING until a super user
-- approves it, and only APPROVED ones are taken off invoices; ones given before this are approved. A waiver is a
-- request: a super user's is approved at once, an admin's waits for one, and approving it adds the invoice adjustment.
ALTER TABLE account_promotions ADD COLUMN status VARCHAR(20) DEFAULT 'APPROVED' NOT NULL;
ALTER TABLE account_promotions ADD COLUMN approved_by VARCHAR(36);
ALTER TABLE account_promotions ADD COLUMN approved_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE account_promotions ADD COLUMN review_note VARCHAR(500);
CREATE TABLE waivers (
    id VARCHAR(36) NOT NULL PRIMARY KEY,
    invoice_id VARCHAR(36) NOT NULL,
    amount_cents BIGINT,
    reason VARCHAR(200) NOT NULL,
    status VARCHAR(20) NOT NULL,
    requested_by VARCHAR(36),
    requested_at TIMESTAMP WITH TIME ZONE NOT NULL,
    reviewed_by VARCHAR(36),
    reviewed_at TIMESTAMP WITH TIME ZONE,
    review_note VARCHAR(500),
    adjustment_id VARCHAR(36),
    updated_by VARCHAR(36),
    updated_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT fk_waivers_invoice FOREIGN KEY (invoice_id) REFERENCES invoices (id),
    CONSTRAINT fk_waivers_adjustment FOREIGN KEY (adjustment_id) REFERENCES invoice_adjustments (id)
);
CREATE INDEX ix_waivers_status ON waivers (status);

--rollback DROP INDEX ix_waivers_status;
--rollback DROP TABLE waivers;
--rollback ALTER TABLE account_promotions DROP COLUMN review_note;
--rollback ALTER TABLE account_promotions DROP COLUMN approved_at;
--rollback ALTER TABLE account_promotions DROP COLUMN approved_by;
--rollback ALTER TABLE account_promotions DROP COLUMN status;

--changeset brendan:029-add-invoice-emailed-at
-- When an invoice was last emailed to the house's owners, with their statement. Missing until it is sent; a failed
-- send leaves it missing so an admin can see which to send again.
ALTER TABLE invoices ADD COLUMN emailed_at TIMESTAMP WITH TIME ZONE;

--rollback ALTER TABLE invoices DROP COLUMN emailed_at;

--changeset brendan:030-add-admin-messages
-- Pushes and emails an admin sent to users, one row per send: who sent it, to which users, what it said, and how many
-- it reached. They only go to registered users, never to typed-in addresses.
CREATE TABLE admin_messages (
    id VARCHAR(36) NOT NULL PRIMARY KEY,
    channel VARCHAR(10) NOT NULL,
    target VARCHAR(20) NOT NULL,
    target_user_id VARCHAR(36),
    target_house_id VARCHAR(36),
    title VARCHAR(100) NOT NULL,
    body VARCHAR(1000) NOT NULL,
    recipients INTEGER NOT NULL,
    failed INTEGER NOT NULL,
    sent_by VARCHAR(36),
    sent_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_by VARCHAR(36),
    updated_at TIMESTAMP WITH TIME ZONE
);

--rollback DROP TABLE admin_messages;
