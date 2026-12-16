package com.bitkulcha.notification_engine.service;

import com.bitkulcha.notification_engine.domain.enums.BillingAccountStatusEnum;
import com.bitkulcha.notification_engine.repository.BillingAccountRepository;
import com.bitkulcha.notification_engine.repository.InvoiceRepository;
import com.bitkulcha.notification_engine.repository.entity.BillingAccountEntity;
import com.bitkulcha.notification_engine.repository.entity.InvoiceEntity;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;

/**
 * Invoices every open account for a month at its plan's price. Each account gets at most one invoice a month, so
 * running it again, by hand or after a restart, only fills in what is missing. Free plans get no invoice. The
 * account's promotions for the month are taken off as lines of their own. Each new invoice is emailed to the house's
 * owners once the run is saved.
 */
@Slf4j
@Service
public class InvoiceRunService {

    static final String INVOICE_NUMBER_FORMAT = "INV-%06d";

    private final BillingAccountRepository accountRepository;
    private final InvoiceRepository invoiceRepository;
    private final BillingAccountService accountService;
    private final InvoiceAdjustmentService adjustmentService;
    private final ApplicationEventPublisher events;
    private final ZoneId zone;
    private final int dueDays;

    public InvoiceRunService(BillingAccountRepository accountRepository, InvoiceRepository invoiceRepository,
                             BillingAccountService accountService, InvoiceAdjustmentService adjustmentService,
                             ApplicationEventPublisher events, @Value("${billing.zone}") ZoneId zone,
                             @Value("${billing.due-days}") int dueDays) {
        this.events = events;
        this.adjustmentService = adjustmentService;
        this.accountRepository = accountRepository;
        this.invoiceRepository = invoiceRepository;
        this.accountService = accountService;
        this.zone = zone;
        this.dueDays = dueDays;
    }

    @Scheduled(cron = "${billing.invoice-cron}", zone = "${billing.zone}")
    public void invoiceThisMonth() {
        int created = run(YearMonth.now(zone), LocalDate.now(zone));
        log.info("Monthly invoicing created {} invoices", created);
    }

    /** Returns how many invoices it created. */
    @Transactional
    public int run(YearMonth period, LocalDate issuedOn) {
        int created = 0;
        for (BillingAccountEntity account : accountRepository.findAllByStatus(BillingAccountStatusEnum.OPEN)) {
            long amount = account.getPlan().getMonthlyAmountCents();
            if (amount <= 0 || invoiceRepository.existsByAccountIdAndPeriod(account.getId(), period.toString())) {
                continue;
            }
            InvoiceEntity invoice = new InvoiceEntity();
            invoice.setAccount(account);
            invoice.setNumber(String.format(INVOICE_NUMBER_FORMAT, invoiceRepository.nextInvoiceNumber()));
            invoice.setPeriod(period.toString());
            invoice.setPlanName(account.getPlan().getName());
            invoice.setAmountCents(amount);
            invoice.setIssuedOn(issuedOn);
            invoice.setDueOn(issuedOn.plusDays(dueDays));
            invoice = invoiceRepository.saveAndFlush(invoice);
            adjustmentService.applyPromotions(invoice);
            accountService.reallocate(account);
            events.publishEvent(new InvoiceCreatedEvent(invoice.getId()));
            created++;
        }
        return created;
    }

    /** Invoices the current month for any open account that doesn't have one yet, dated today. */
    @Transactional
    public int runNow() {
        return run(YearMonth.now(zone), LocalDate.now(zone));
    }
}
