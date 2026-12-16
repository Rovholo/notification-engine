package com.bitkulcha.notification_engine.service;

import com.bitkulcha.notification_engine.domain.model.BillingAccountModel;
import com.bitkulcha.notification_engine.domain.model.EmailAttachmentImmtbl;
import com.bitkulcha.notification_engine.domain.model.EmailMessageModel;
import com.bitkulcha.notification_engine.domain.model.EmailMessageModelImmtbl;
import com.bitkulcha.notification_engine.domain.model.InvoiceModel;
import com.bitkulcha.notification_engine.exception.BillingConflictException;
import com.bitkulcha.notification_engine.repository.HouseRepository;
import com.bitkulcha.notification_engine.repository.entity.UserEntity;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Emails invoices and statements to a house's owners as PDFs. Each new invoice goes out with a statement from the
 * start of the month before it, so owners see last month's payments too. Residents aren't sent anything. A failed
 * send leaves the invoice marked as not emailed, for an admin to send again.
 */
@Slf4j
@Service
public class BillingEmailService {

    static final String PDF = "application/pdf";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH);
    private static final String SIGN_OFF = "\n\nThe HomeQ team";

    private final BillingAccountService accountService;
    private final BillingDocumentService documentService;
    private final HouseRepository houseRepository;
    private final EmailService emailService;
    private final BillingBusiness business;

    public BillingEmailService(BillingAccountService accountService, BillingDocumentService documentService,
                               HouseRepository houseRepository, EmailService emailService,
                               BillingBusiness business) {
        this.accountService = accountService;
        this.documentService = documentService;
        this.houseRepository = houseRepository;
        this.emailService = emailService;
        this.business = business;
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onInvoiceCreated(InvoiceCreatedEvent event) {
        try {
            emailInvoice(event.invoiceId());
        } catch (RuntimeException e) {
            log.error("Could not email invoice {}; it stays marked as not emailed", event.invoiceId(), e);
        }
    }

    /** Sends the invoice and its statement, marks the invoice as emailed, and returns who it went to. */
    @Transactional
    public List<String> emailInvoice(UUID invoiceId) {
        InvoiceModel invoice = accountService.getInvoice(invoiceId);
        BillingAccountModel account = accountService.getAccount(invoice.getAccountId());
        List<String> owners = ownerEmails(account);
        LocalDate from = YearMonth.parse(invoice.getPeriod()).minusMonths(1).atDay(1);
        LocalDate to = invoice.getIssuedOn();
        long due = invoice.getAmountCents() - invoice.getAdjustmentCents() - invoice.getPaidCents();
        String month = YearMonth.parse(invoice.getPeriod()).format(MONTH);
        String amount = due > 0
                ? "Amount due: " + BillingPdfRenderer.money(due) + " by " + invoice.getDueOn().format(DAY) + "."
                : "There is nothing to pay on this invoice.";
        emailService.sendEmail(EmailMessageModelImmtbl.builder()
                .to(owners)
                .subject("Your HomeQ invoice " + invoice.getNumber() + " for " + month)
                .body("Hi,\n\nYour HomeQ invoice " + invoice.getNumber() + " for " + account.getHouseName() + ", "
                        + month + ", is attached with your latest statement.\n\n" + amount + howToPay(account)
                        + SIGN_OFF)
                .addAttachments(attachment(BillingDocumentService.invoiceFileName(invoice.getNumber()),
                        documentService.invoicePdf(invoiceId)))
                .addAttachments(attachment(BillingDocumentService.statementFileName(account.getAccountNumber(), to),
                        documentService.statementPdf(account.getId(), from, to)))
                .build());
        accountService.findInvoice(invoiceId).setEmailedAt(Instant.now());
        return owners;
    }

    /** Sends a statement for any dates, and returns who it went to. */
    @Transactional(readOnly = true)
    public List<String> emailStatement(UUID accountId, LocalDate from, LocalDate to) {
        BillingAccountModel account = accountService.getAccount(accountId);
        List<String> owners = ownerEmails(account);
        byte[] statement = documentService.statementPdf(accountId, from, to);
        String balance = account.getBalanceCents() > 0
                ? "Balance due: " + BillingPdfRenderer.money(account.getBalanceCents()) + "."
                : "Your account is paid up.";
        emailService.sendEmail(EmailMessageModelImmtbl.builder()
                .to(owners)
                .subject("Your HomeQ statement for " + account.getHouseName())
                .body("Hi,\n\nYour HomeQ statement for " + account.getHouseName() + ", " + from.format(DAY) + " to "
                        + to.format(DAY) + ", is attached.\n\n" + balance + howToPay(account) + SIGN_OFF)
                .addAttachments(attachment(BillingDocumentService.statementFileName(account.getAccountNumber(), to),
                        statement))
                .build());
        return owners;
    }

    private String howToPay(BillingAccountModel account) {
        StringBuilder text = new StringBuilder("\n\nPay by EFT and use " + account.getAccountNumber()
                + " as the reference.");
        if (!business.bankName().isBlank()) text.append("\nBank: ").append(business.bankName());
        if (!business.bankAccountName().isBlank()) text.append("\nAccount name: ").append(business.bankAccountName());
        if (!business.bankAccountNumber().isBlank()) {
            text.append("\nAccount number: ").append(business.bankAccountNumber());
        }
        if (!business.bankBranchCode().isBlank()) text.append("\nBranch code: ").append(business.bankBranchCode());
        if (!business.email().isBlank()) {
            text.append("\n\nEmail your proof of payment to ").append(business.email()).append('.');
        }
        return text.toString();
    }

    private List<String> ownerEmails(BillingAccountModel account) {
        List<String> emails = houseRepository.findById(account.getHouseId())
                .map(house -> house.getOwners().stream().map(UserEntity::getEmail).sorted().toList())
                .orElse(List.of());
        if (emails.isEmpty()) throw new BillingConflictException("This account's house has no owners to email");
        return emails;
    }

    private static EmailMessageModel.EmailAttachment attachment(String fileName, byte[] content) {
        return EmailAttachmentImmtbl.builder().fileName(fileName).contentType(PDF).content(content).build();
    }
}
