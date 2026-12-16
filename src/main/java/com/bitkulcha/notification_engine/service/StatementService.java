package com.bitkulcha.notification_engine.service;

import com.bitkulcha.notification_engine.domain.enums.InvoiceStatusEnum;
import com.bitkulcha.notification_engine.domain.model.StatementModel;
import com.bitkulcha.notification_engine.domain.model.StatementEntryImmtbl;
import com.bitkulcha.notification_engine.domain.model.StatementModelImmtbl;
import com.bitkulcha.notification_engine.exception.BillingConflictException;
import com.bitkulcha.notification_engine.repository.InvoiceAdjustmentRepository;
import com.bitkulcha.notification_engine.repository.InvoiceRepository;
import com.bitkulcha.notification_engine.repository.PaymentRepository;
import com.bitkulcha.notification_engine.repository.entity.BillingAccountEntity;
import com.bitkulcha.notification_engine.repository.entity.InvoiceAdjustmentEntity;
import com.bitkulcha.notification_engine.repository.entity.InvoiceEntity;
import com.bitkulcha.notification_engine.repository.entity.PaymentEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * An account's invoices, reductions and payments between two dates, with the balance before, after and along the
 * way. Invoices show their full price and each promotion or waiver is a credit line of its own.
 */
@Service
public class StatementService {

    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH);

    private final BillingAccountService accountService;
    private final InvoiceRepository invoiceRepository;
    private final PaymentRepository paymentRepository;
    private final InvoiceAdjustmentRepository adjustmentRepository;

    public StatementService(BillingAccountService accountService, InvoiceRepository invoiceRepository,
                            PaymentRepository paymentRepository, InvoiceAdjustmentRepository adjustmentRepository) {
        this.adjustmentRepository = adjustmentRepository;
        this.accountService = accountService;
        this.invoiceRepository = invoiceRepository;
        this.paymentRepository = paymentRepository;
    }

    @Transactional(readOnly = true)
    public StatementModel statement(UUID accountId, LocalDate from, LocalDate to) {
        if (to.isBefore(from)) throw new BillingConflictException("The statement must end on or after its start");
        BillingAccountEntity account = accountService.findAccount(accountId);
        List<InvoiceEntity> invoices = invoiceRepository.findAllByAccountIdOrderByIssuedOnAscNumberAsc(accountId)
                .stream().filter(invoice -> invoice.getStatus() != InvoiceStatusEnum.VOID).toList();
        List<PaymentEntity> payments = paymentRepository.findAllByAccountIdOrderByReceivedOnAscRecordedAtAsc(accountId);
        List<InvoiceAdjustmentEntity> adjustments =
                adjustmentRepository.findAllByInvoiceAccountIdOrderByAppliedOnAscCreatedAtAsc(accountId).stream()
                        .filter(a -> a.getInvoice().getStatus() != InvoiceStatusEnum.VOID).toList();

        long opening = invoices.stream().filter(i -> i.getIssuedOn().isBefore(from))
                .mapToLong(InvoiceEntity::getAmountCents).sum()
                - adjustments.stream().filter(a -> a.getAppliedOn().isBefore(from))
                .mapToLong(InvoiceAdjustmentEntity::getAmountCents).sum()
                - payments.stream().filter(p -> p.getReceivedOn().isBefore(from))
                .mapToLong(PaymentEntity::getAmountCents).sum();

        List<Line> lines = new ArrayList<>();
        invoices.stream().filter(i -> within(i.getIssuedOn(), from, to)).forEach(i -> lines.add(new Line(
                i.getIssuedOn(), 0, "Invoice " + i.getNumber() + " - " + i.getPlanName() + ", "
                + YearMonth.parse(i.getPeriod()).format(MONTH), i.getAmountCents(), 0)));
        adjustments.stream().filter(a -> within(a.getAppliedOn(), from, to)).forEach(a -> lines.add(new Line(
                a.getAppliedOn(), 1, a.getDescription() + " (" + a.getInvoice().getNumber() + ")", 0,
                a.getAmountCents())));
        payments.stream().filter(p -> within(p.getReceivedOn(), from, to)).forEach(p -> lines.add(new Line(
                p.getReceivedOn(), 2, p.getReference() == null ? "Payment received"
                : "Payment received - " + p.getReference(), 0, p.getAmountCents())));
        lines.sort(Comparator.comparing(Line::date).thenComparingInt(Line::order));

        long balance = opening;
        List<StatementModel.StatementEntry> entries = new ArrayList<>();
        for (Line line : lines) {
            balance += line.debit() - line.credit();
            entries.add(StatementEntryImmtbl.builder()
                    .date(line.date())
                    .description(line.description())
                    .debitCents(line.debit())
                    .creditCents(line.credit())
                    .balanceCents(balance)
                    .build());
        }
        return StatementModelImmtbl.builder()
                .account(accountService.toModel(account))
                .from(from)
                .to(to)
                .openingBalanceCents(opening)
                .entries(entries)
                .closingBalanceCents(balance)
                .build();
    }

    private static boolean within(LocalDate date, LocalDate from, LocalDate to) {
        return !date.isBefore(from) && !date.isAfter(to);
    }

    private record Line(LocalDate date, int order, String description, long debit, long credit) {
    }
}
