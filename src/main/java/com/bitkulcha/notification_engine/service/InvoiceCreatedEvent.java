package com.bitkulcha.notification_engine.service;

import java.util.UUID;

/** Monthly invoicing made an invoice, which goes to the house's owners by email once it is saved. */
public record InvoiceCreatedEvent(UUID invoiceId) {
}
