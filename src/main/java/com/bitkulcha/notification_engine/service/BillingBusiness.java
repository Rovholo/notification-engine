package com.bitkulcha.notification_engine.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** The business details printed on invoices and statements, from the billing.business settings. */
@Component
public record BillingBusiness(
        @Value("${billing.business.name}") String name,
        @Value("${billing.business.address}") String address,
        @Value("${billing.business.email}") String email,
        @Value("${billing.business.phone}") String phone,
        @Value("${billing.business.bank-name}") String bankName,
        @Value("${billing.business.bank-account-name}") String bankAccountName,
        @Value("${billing.business.bank-account-number}") String bankAccountNumber,
        @Value("${billing.business.bank-branch-code}") String bankBranchCode) {
}
