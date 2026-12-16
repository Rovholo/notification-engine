package com.bitkulcha.notification_engine.service;

import com.bitkulcha.notification_engine.domain.enums.AdjustmentKindEnum;
import com.bitkulcha.notification_engine.domain.enums.ApprovalStatusEnum;
import com.bitkulcha.notification_engine.domain.enums.InvoiceStatusEnum;
import com.bitkulcha.notification_engine.domain.enums.PromotionKindEnum;
import com.bitkulcha.notification_engine.domain.model.AdjustmentModel;
import com.bitkulcha.notification_engine.domain.model.AdjustmentModelImmtbl;
import com.bitkulcha.notification_engine.domain.model.WaiverModel;
import com.bitkulcha.notification_engine.domain.model.WaiverModelImmtbl;
import com.bitkulcha.notification_engine.exception.BillingConflictException;
import com.bitkulcha.notification_engine.exception.BillingNotFoundException;
import com.bitkulcha.notification_engine.repository.AccountPromotionRepository;
import com.bitkulcha.notification_engine.repository.InvoiceAdjustmentRepository;
import com.bitkulcha.notification_engine.repository.WaiverRepository;
import com.bitkulcha.notification_engine.repository.entity.AccountPromotionEntity;
import com.bitkulcha.notification_engine.repository.entity.InvoiceAdjustmentEntity;
import com.bitkulcha.notification_engine.repository.entity.InvoiceEntity;
import com.bitkulcha.notification_engine.repository.entity.PromotionEntity;
import com.bitkulcha.notification_engine.repository.entity.WaiverEntity;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Reductions on invoices. The invoice keeps its full price and each reduction is a line of its own, so invoices and
 * statements show what was charged, what was taken off and why. Reductions never take an invoice below zero.
 */
@Service
public class InvoiceAdjustmentService {

    static final String PROMOTION_PREFIX = "Promotion: ";
    static final String WAIVER_PREFIX = "Waived: ";
    static final String SUPER_USER_WAIVERS = "Only a super user can approve or reject waivers";

    private final InvoiceAdjustmentRepository adjustmentRepository;
    private final AccountPromotionRepository accountPromotionRepository;
    private final BillingAccountService accountService;
    private final WaiverRepository waiverRepository;
    private final SuperUserCheck superUserCheck;
    private final ZoneId zone;

    public InvoiceAdjustmentService(InvoiceAdjustmentRepository adjustmentRepository,
                                    AccountPromotionRepository accountPromotionRepository,
                                    BillingAccountService accountService, WaiverRepository waiverRepository,
                                    SuperUserCheck superUserCheck, @Value("${billing.zone}") ZoneId zone) {
        this.waiverRepository = waiverRepository;
        this.superUserCheck = superUserCheck;
        this.adjustmentRepository = adjustmentRepository;
        this.accountPromotionRepository = accountPromotionRepository;
        this.accountService = accountService;
        this.zone = zone;
    }

    /** Takes off every approved promotion the account has for the invoice's month, in the order they were given. */
    void applyPromotions(InvoiceEntity invoice) {
        for (AccountPromotionEntity given
                : accountPromotionRepository.findAllByAccountIdOrderByCreatedAtAsc(invoice.getAccount().getId())) {
            if (given.getStatus() != ApprovalStatusEnum.APPROVED || !given.covers(invoice.getPeriod())) continue;
            PromotionEntity promotion = given.getPromotion();
            long amount = Math.min(promotion.discountOn(invoice.getAmountCents()), invoice.dueCents());
            if (amount <= 0) continue;
            String label = promotion.getKind() == PromotionKindEnum.PERCENT
                    ? promotion.getName() + " (" + promotion.getPercent() + "%)" : promotion.getName();
            add(invoice, AdjustmentKindEnum.PROMOTION, PROMOTION_PREFIX + label, amount, invoice.getIssuedOn(),
                    given, null);
        }
    }

    /**
     * Asks to take some or, without an amount, all of what is still due off an invoice already sent. A super user's
     * waiver applies at once; an admin's waits until a super user approves it.
     */
    @Transactional
    public WaiverModel waive(UUID invoiceId, Long amountCents, String reason, UUID requestedBy) {
        InvoiceEntity invoice = accountService.findInvoice(invoiceId);
        waivedAmount(invoice, amountCents);
        WaiverEntity waiver = new WaiverEntity();
        waiver.setInvoice(invoice);
        waiver.setAmountCents(amountCents);
        waiver.setReason(reason.strip());
        waiver.setRequestedBy(requestedBy);
        waiver.setRequestedAt(Instant.now());
        waiver = waiverRepository.save(waiver);
        if (superUserCheck.isSuperUser(requestedBy)) apply(waiver, null, requestedBy);
        return toModel(waiver);
    }

    /** Applies a waiting waiver, checking the amount against what the invoice is for now. */
    @Transactional
    public WaiverModel approveWaiver(UUID waiverId, String note, UUID actorId) {
        superUserCheck.require(actorId, SUPER_USER_WAIVERS);
        WaiverEntity waiver = pending(waiverId);
        apply(waiver, note, actorId);
        return toModel(waiver);
    }

    @Transactional
    public WaiverModel rejectWaiver(UUID waiverId, String note, UUID actorId) {
        superUserCheck.require(actorId, SUPER_USER_WAIVERS);
        WaiverEntity waiver = pending(waiverId);
        review(waiver, ApprovalStatusEnum.REJECTED, note, actorId);
        return toModel(waiver);
    }

    @Transactional(readOnly = true)
    public List<WaiverModel> waivers(ApprovalStatusEnum status) {
        return waiverRepository.findAllByStatusOrderByRequestedAtAsc(status).stream()
                .map(InvoiceAdjustmentService::toModel)
                .toList();
    }

    private void apply(WaiverEntity waiver, String note, UUID actorId) {
        InvoiceEntity invoice = waiver.getInvoice();
        long amount = waivedAmount(invoice, waiver.getAmountCents());
        waiver.setAdjustment(add(invoice, AdjustmentKindEnum.WAIVER, WAIVER_PREFIX + waiver.getReason(), amount,
                LocalDate.now(zone), null, actorId));
        review(waiver, ApprovalStatusEnum.APPROVED, note, actorId);
        accountService.reallocate(invoice.getAccount());
    }

    private static long waivedAmount(InvoiceEntity invoice, Long amountCents) {
        if (invoice.getStatus() == InvoiceStatusEnum.VOID) {
            throw new BillingConflictException("A voided invoice can't be waived");
        }
        long amount = amountCents != null ? amountCents : invoice.dueCents();
        if (amount <= 0 || amount > invoice.dueCents()) {
            throw new BillingConflictException("The amount must be more than zero and at most what the invoice is for");
        }
        return amount;
    }

    private static void review(WaiverEntity waiver, ApprovalStatusEnum status, String note, UUID actorId) {
        waiver.setStatus(status);
        waiver.setReviewedBy(actorId);
        waiver.setReviewedAt(Instant.now());
        waiver.setReviewNote(note == null || note.isBlank() ? null : note.strip());
    }

    private WaiverEntity pending(UUID waiverId) {
        WaiverEntity waiver = waiverRepository.findById(waiverId)
                .orElseThrow(() -> new BillingNotFoundException("No such waiver"));
        if (waiver.getStatus() != ApprovalStatusEnum.PENDING) {
            throw new BillingConflictException("This waiver was already approved or rejected");
        }
        return waiver;
    }

    @Transactional(readOnly = true)
    public List<AdjustmentModel> forInvoice(UUID invoiceId) {
        return adjustmentRepository.findAllByInvoiceIdOrderByCreatedAtAsc(invoiceId).stream()
                .map(InvoiceAdjustmentService::toModel)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<AdjustmentModel> forAccount(UUID accountId) {
        return adjustmentRepository.findAllByInvoiceAccountIdOrderByAppliedOnAscCreatedAtAsc(accountId).stream()
                .map(InvoiceAdjustmentService::toModel)
                .toList();
    }

    private InvoiceAdjustmentEntity add(InvoiceEntity invoice, AdjustmentKindEnum kind, String description,
                                        long amount, LocalDate appliedOn, AccountPromotionEntity given,
                                        UUID createdBy) {
        InvoiceAdjustmentEntity adjustment = new InvoiceAdjustmentEntity();
        adjustment.setInvoice(invoice);
        adjustment.setKind(kind);
        adjustment.setDescription(description.length() > 255 ? description.substring(0, 255) : description);
        adjustment.setAmountCents(amount);
        adjustment.setAppliedOn(appliedOn);
        adjustment.setAccountPromotion(given);
        adjustment.setCreatedBy(createdBy);
        adjustment.setCreatedAt(Instant.now());
        invoice.setAdjustmentCents(invoice.getAdjustmentCents() + amount);
        return adjustmentRepository.save(adjustment);
    }

    private static WaiverModel toModel(WaiverEntity waiver) {
        return WaiverModelImmtbl.builder()
                .id(waiver.getId())
                .invoiceId(waiver.getInvoice().getId())
                .invoiceNumber(waiver.getInvoice().getNumber())
                .accountNumber(waiver.getInvoice().getAccount().getAccountNumber())
                .amountCents(Optional.ofNullable(waiver.getAmountCents()))
                .appliedCents(Optional.ofNullable(waiver.getAdjustment()).map(InvoiceAdjustmentEntity::getAmountCents))
                .reason(waiver.getReason())
                .status(waiver.getStatus())
                .requestedBy(Optional.ofNullable(waiver.getRequestedBy()))
                .requestedAt(waiver.getRequestedAt())
                .reviewedBy(Optional.ofNullable(waiver.getReviewedBy()))
                .reviewedAt(Optional.ofNullable(waiver.getReviewedAt()))
                .reviewNote(Optional.ofNullable(waiver.getReviewNote()))
                .build();
    }

    static AdjustmentModel toModel(InvoiceAdjustmentEntity adjustment) {
        return AdjustmentModelImmtbl.builder()
                .id(adjustment.getId())
                .invoiceId(adjustment.getInvoice().getId())
                .invoiceNumber(adjustment.getInvoice().getNumber())
                .kind(adjustment.getKind())
                .description(adjustment.getDescription())
                .amountCents(adjustment.getAmountCents())
                .appliedOn(adjustment.getAppliedOn())
                .createdBy(Optional.ofNullable(adjustment.getCreatedBy()))
                .build();
    }
}
