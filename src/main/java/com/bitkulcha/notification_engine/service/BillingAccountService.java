package com.bitkulcha.notification_engine.service;

import com.bitkulcha.notification_engine.domain.enums.BillingAccountStatusEnum;
import com.bitkulcha.notification_engine.domain.enums.InvoiceStatusEnum;
import com.bitkulcha.notification_engine.domain.enums.PaymentSourceEnum;
import com.bitkulcha.notification_engine.domain.model.BillingAccountModel;
import com.bitkulcha.notification_engine.domain.model.BillingAccountModelImmtbl;
import com.bitkulcha.notification_engine.domain.model.InvoiceModel;
import com.bitkulcha.notification_engine.domain.model.InvoiceModelImmtbl;
import com.bitkulcha.notification_engine.domain.model.PaymentModel;
import com.bitkulcha.notification_engine.domain.model.PaymentModelImmtbl;
import com.bitkulcha.notification_engine.exception.BillingConflictException;
import com.bitkulcha.notification_engine.exception.BillingNotFoundException;
import com.bitkulcha.notification_engine.exception.HouseNotFoundException;
import com.bitkulcha.notification_engine.repository.BillingAccountRepository;
import com.bitkulcha.notification_engine.repository.BillingPlanRepository;
import com.bitkulcha.notification_engine.repository.HouseRepository;
import com.bitkulcha.notification_engine.repository.InvoiceRepository;
import com.bitkulcha.notification_engine.repository.PaymentRepository;
import com.bitkulcha.notification_engine.repository.entity.BillingAccountEntity;
import com.bitkulcha.notification_engine.repository.entity.BillingPlanEntity;
import com.bitkulcha.notification_engine.repository.entity.HouseEntity;
import com.bitkulcha.notification_engine.repository.entity.InvoiceEntity;
import com.bitkulcha.notification_engine.repository.entity.PaymentEntity;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Billing accounts, one per house, and the money on them. Payments are applied to the oldest invoices first, and
 * that is worked out again from scratch after every change, so invoices always agree with the payments.
 */
@Service
public class BillingAccountService {

    static final String ACCOUNT_NUMBER_FORMAT = "HQ%06d";

    private final BillingAccountRepository accountRepository;
    private final BillingPlanRepository planRepository;
    private final InvoiceRepository invoiceRepository;
    private final PaymentRepository paymentRepository;
    private final HouseRepository houseRepository;
    private final ZoneId zone;

    public BillingAccountService(BillingAccountRepository accountRepository, BillingPlanRepository planRepository,
                                 InvoiceRepository invoiceRepository, PaymentRepository paymentRepository,
                                 HouseRepository houseRepository, @Value("${billing.zone}") ZoneId zone) {
        this.accountRepository = accountRepository;
        this.planRepository = planRepository;
        this.invoiceRepository = invoiceRepository;
        this.paymentRepository = paymentRepository;
        this.houseRepository = houseRepository;
        this.zone = zone;
    }

    @Transactional
    public BillingAccountModel openAccount(UUID houseId, UUID planId) {
        HouseEntity house = houseRepository.findById(houseId)
                .orElseThrow(() -> new HouseNotFoundException("No such house"));
        if (accountRepository.existsByHouseId(houseId)) {
            throw new BillingConflictException("This house already has an account");
        }
        BillingPlanEntity plan = findPlan(planId);
        if (!plan.isActive()) throw new BillingConflictException("That plan is no longer offered");
        BillingAccountEntity account = new BillingAccountEntity();
        account.setAccountNumber(String.format(ACCOUNT_NUMBER_FORMAT, accountRepository.nextAccountNumber()));
        account.setHouseId(houseId);
        account.setHouseName(house.getName());
        account.setPlan(plan);
        account.setOpenedAt(Instant.now());
        return toModel(accountRepository.save(account), house.getName());
    }

    /** Changes the plan from the next invoice, or closes or reopens the account. Closed accounts aren't invoiced. */
    @Transactional
    public BillingAccountModel updateAccount(UUID accountId, UUID planId, BillingAccountStatusEnum status) {
        BillingAccountEntity account = findAccount(accountId);
        if (planId != null && !planId.equals(account.getPlan().getId())) {
            BillingPlanEntity plan = findPlan(planId);
            if (!plan.isActive()) throw new BillingConflictException("That plan is no longer offered");
            account.setPlan(plan);
        }
        if (status != null) account.setStatus(status);
        return toModel(account);
    }

    @Transactional(readOnly = true)
    public List<BillingAccountModel> listAccounts() {
        List<BillingAccountEntity> accounts = accountRepository.findAll();
        Map<UUID, String> names = houseNames(accounts.stream().map(BillingAccountEntity::getHouseId).toList());
        return accounts.stream()
                .sorted(Comparator.comparing(BillingAccountEntity::getAccountNumber))
                .map(account -> toModel(account, names.getOrDefault(account.getHouseId(), account.getHouseName())))
                .toList();
    }

    @Transactional(readOnly = true)
    public BillingAccountModel getAccount(UUID accountId) {
        return toModel(findAccount(accountId));
    }

    @Transactional(readOnly = true)
    public BillingAccountModel accountForHouse(UUID houseId) {
        return accountRepository.findByHouseId(houseId)
                .map(this::toModel)
                .orElseThrow(() -> new BillingNotFoundException("This house has no billing account"));
    }

    /** The account of each of these houses that has one. */
    @Transactional(readOnly = true)
    public Map<UUID, BillingAccountModel> accountsForHouses(Collection<UUID> houseIds) {
        if (houseIds.isEmpty()) return Map.of();
        return accountRepository.findAllByHouseIdIn(houseIds).stream()
                .map(this::toModel)
                .collect(Collectors.toMap(BillingAccountModel::getHouseId, Function.identity()));
    }

    @Transactional(readOnly = true)
    public List<InvoiceModel> invoices(UUID accountId) {
        findAccount(accountId);
        return invoiceRepository.findAllByAccountIdOrderByIssuedOnAscNumberAsc(accountId).stream()
                .map(BillingAccountService::toModel)
                .toList();
    }

    @Transactional(readOnly = true)
    public InvoiceModel getInvoice(UUID invoiceId) {
        return toModel(findInvoice(invoiceId));
    }

    @Transactional(readOnly = true)
    public List<PaymentModel> payments(UUID accountId) {
        findAccount(accountId);
        return paymentRepository.findAllByAccountIdOrderByReceivedOnAscRecordedAtAsc(accountId).stream()
                .map(BillingAccountService::toModel)
                .toList();
    }

    @Transactional
    public PaymentModel recordPayment(UUID accountId, long amountCents, LocalDate receivedOn, PaymentSourceEnum source,
                                      String reference, String note, UUID recordedBy) {
        if (amountCents <= 0) throw new BillingConflictException("A payment must be more than zero");
        BillingAccountEntity account = findAccount(accountId);
        PaymentEntity payment = new PaymentEntity();
        payment.setAccount(account);
        payment.setAmountCents(amountCents);
        payment.setReceivedOn(receivedOn);
        payment.setSource(source);
        payment.setReference(blankToNull(reference));
        payment.setNote(blankToNull(note));
        payment.setRecordedBy(recordedBy);
        payment.setRecordedAt(Instant.now());
        paymentRepository.save(payment);
        reallocate(account);
        return toModel(payment);
    }

    /** A voided invoice no longer counts, and any payment it had moves to the account's other invoices. */
    @Transactional
    public InvoiceModel voidInvoice(UUID invoiceId) {
        InvoiceEntity invoice = findInvoice(invoiceId);
        if (invoice.getStatus() == InvoiceStatusEnum.VOID) return toModel(invoice);
        invoice.setStatus(InvoiceStatusEnum.VOID);
        invoice.setPaidCents(0);
        reallocate(invoice.getAccount());
        return toModel(invoice);
    }

    /** Spreads every payment on the account over its invoices, oldest first. */
    void reallocate(BillingAccountEntity account) {
        long available = paymentRepository.findAllByAccountIdOrderByReceivedOnAscRecordedAtAsc(account.getId())
                .stream().mapToLong(PaymentEntity::getAmountCents).sum();
        for (InvoiceEntity invoice : invoiceRepository.findAllByAccountIdOrderByIssuedOnAscNumberAsc(account.getId())) {
            if (invoice.getStatus() == InvoiceStatusEnum.VOID) continue;
            long paid = Math.min(available, invoice.dueCents());
            available -= paid;
            invoice.setPaidCents(paid);
            invoice.setStatus(paid == invoice.dueCents() ? InvoiceStatusEnum.PAID
                    : paid > 0 ? InvoiceStatusEnum.PARTLY_PAID : InvoiceStatusEnum.OPEN);
        }
    }

    InvoiceEntity findInvoice(UUID invoiceId) {
        return invoiceRepository.findById(invoiceId)
                .orElseThrow(() -> new BillingNotFoundException("No such invoice"));
    }

    BillingAccountEntity findAccount(UUID accountId) {
        return accountRepository.findById(accountId)
                .orElseThrow(() -> new BillingNotFoundException("No such account"));
    }

    BillingAccountModel toModel(BillingAccountEntity account) {
        String name = houseRepository.findById(account.getHouseId()).map(HouseEntity::getName)
                .orElse(account.getHouseName());
        return toModel(account, name);
    }

    private BillingAccountModel toModel(BillingAccountEntity account, String houseName) {
        List<InvoiceEntity> invoices = invoiceRepository.findAllByAccountIdOrderByIssuedOnAscNumberAsc(account.getId());
        List<InvoiceEntity> counted = invoices.stream()
                .filter(invoice -> invoice.getStatus() != InvoiceStatusEnum.VOID)
                .toList();
        long invoiced = counted.stream().mapToLong(InvoiceEntity::dueCents).sum();
        long adjusted = counted.stream().mapToLong(InvoiceEntity::getAdjustmentCents).sum();
        long paid = paymentRepository.findAllByAccountIdOrderByReceivedOnAscRecordedAtAsc(account.getId()).stream()
                .mapToLong(PaymentEntity::getAmountCents)
                .sum();
        LocalDate today = LocalDate.now(zone);
        long overdue = invoices.stream()
                .filter(invoice -> invoice.getDueOn().isBefore(today))
                .mapToLong(InvoiceEntity::outstandingCents)
                .sum();
        return BillingAccountModelImmtbl.builder()
                .id(account.getId())
                .accountNumber(account.getAccountNumber())
                .houseId(account.getHouseId())
                .houseName(houseName)
                .plan(BillingPlanService.toModel(account.getPlan()))
                .status(account.getStatus())
                .openedAt(account.getOpenedAt())
                .balanceCents(invoiced - paid)
                .overdueCents(overdue)
                .adjustedCents(adjusted)
                .updatedBy(Optional.ofNullable(account.getUpdatedBy()))
                .updatedAt(Optional.ofNullable(account.getUpdatedAt()))
                .build();
    }

    static InvoiceModel toModel(InvoiceEntity invoice) {
        return InvoiceModelImmtbl.builder()
                .id(invoice.getId())
                .accountId(invoice.getAccount().getId())
                .accountNumber(invoice.getAccount().getAccountNumber())
                .number(invoice.getNumber())
                .period(invoice.getPeriod())
                .planName(invoice.getPlanName())
                .amountCents(invoice.getAmountCents())
                .adjustmentCents(invoice.getAdjustmentCents())
                .paidCents(invoice.getPaidCents())
                .issuedOn(invoice.getIssuedOn())
                .dueOn(invoice.getDueOn())
                .status(invoice.getStatus())
                .emailedAt(Optional.ofNullable(invoice.getEmailedAt()))
                .build();
    }

    static PaymentModel toModel(PaymentEntity payment) {
        return PaymentModelImmtbl.builder()
                .id(payment.getId())
                .accountId(payment.getAccount().getId())
                .amountCents(payment.getAmountCents())
                .receivedOn(payment.getReceivedOn())
                .source(payment.getSource())
                .reference(Optional.ofNullable(payment.getReference()))
                .note(Optional.ofNullable(payment.getNote()))
                .recordedBy(Optional.ofNullable(payment.getRecordedBy()))
                .recordedAt(payment.getRecordedAt())
                .build();
    }

    private Map<UUID, String> houseNames(Collection<UUID> houseIds) {
        return houseRepository.findAllById(houseIds).stream()
                .collect(Collectors.toMap(HouseEntity::getId, HouseEntity::getName));
    }

    private BillingPlanEntity findPlan(UUID planId) {
        return planRepository.findById(planId).orElseThrow(() -> new BillingNotFoundException("No such plan"));
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }
}
