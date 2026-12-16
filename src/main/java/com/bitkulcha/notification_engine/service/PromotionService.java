package com.bitkulcha.notification_engine.service;

import com.bitkulcha.notification_engine.domain.enums.ApprovalStatusEnum;
import com.bitkulcha.notification_engine.domain.enums.InvoiceStatusEnum;
import com.bitkulcha.notification_engine.domain.enums.PromotionKindEnum;
import com.bitkulcha.notification_engine.domain.model.AccountPromotionModel;
import com.bitkulcha.notification_engine.domain.model.AccountPromotionModelImmtbl;
import com.bitkulcha.notification_engine.domain.model.PromotionModel;
import com.bitkulcha.notification_engine.domain.model.PromotionModelImmtbl;
import com.bitkulcha.notification_engine.exception.BillingConflictException;
import com.bitkulcha.notification_engine.exception.BillingNotFoundException;
import com.bitkulcha.notification_engine.repository.AccountPromotionRepository;
import com.bitkulcha.notification_engine.repository.HouseRepository;
import com.bitkulcha.notification_engine.repository.InvoiceAdjustmentRepository;
import com.bitkulcha.notification_engine.repository.PromotionRepository;
import com.bitkulcha.notification_engine.repository.entity.AccountPromotionEntity;
import com.bitkulcha.notification_engine.repository.entity.HouseEntity;
import com.bitkulcha.notification_engine.repository.entity.PromotionEntity;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Promotions and the accounts they are given to. A promotion takes a percentage or a fixed amount off every invoice
 * from its start month until its end month, or until it is ended. It applies when invoices are made, so changing or
 * ending one leaves invoices already sent as they were; use a waiver for those. Only a super user can create or change
 * a promotion. One given to an account by a super user applies at once; one given by an admin waits for a super user
 * to approve it, and invoices made before that don't get it.
 */
@Service
public class PromotionService {

    private static final Sort BY_NAME = Sort.by("name");
    private static final int MAX_PERCENT = 100;
    static final String SUPER_USER_PROMOTIONS = "Only a super user can create or change promotions";
    static final String SUPER_USER_APPROVAL = "Only a super user can approve or reject promotions";

    private final PromotionRepository promotionRepository;
    private final AccountPromotionRepository accountPromotionRepository;
    private final BillingAccountService accountService;
    private final InvoiceAdjustmentRepository adjustmentRepository;
    private final HouseRepository houseRepository;
    private final SuperUserCheck superUserCheck;
    private final ZoneId zone;

    public PromotionService(PromotionRepository promotionRepository,
                            AccountPromotionRepository accountPromotionRepository,
                            BillingAccountService accountService, InvoiceAdjustmentRepository adjustmentRepository,
                            HouseRepository houseRepository, SuperUserCheck superUserCheck,
                            @Value("${billing.zone}") ZoneId zone) {
        this.superUserCheck = superUserCheck;
        this.adjustmentRepository = adjustmentRepository;
        this.houseRepository = houseRepository;
        this.promotionRepository = promotionRepository;
        this.accountPromotionRepository = accountPromotionRepository;
        this.accountService = accountService;
        this.zone = zone;
    }

    @Transactional(readOnly = true)
    public List<PromotionModel> promotions() {
        return promotionRepository.findAll(BY_NAME).stream().map(PromotionService::toModel).toList();
    }

    @Transactional
    public PromotionModel createPromotion(UUID actorId, String name, PromotionKindEnum kind, Integer percent,
                                          Long amountCents) {
        superUserCheck.require(actorId, SUPER_USER_PROMOTIONS);
        String trimmed = name.strip();
        if (promotionRepository.existsByNameIgnoreCase(trimmed)) {
            throw new BillingConflictException("A promotion with that name already exists");
        }
        PromotionEntity promotion = new PromotionEntity();
        promotion.setName(trimmed);
        setValue(promotion, kind, percent, amountCents);
        return toModel(promotionRepository.save(promotion));
    }

    /** An inactive promotion can't be given to more accounts; accounts that have it keep it until it ends. */
    @Transactional
    public PromotionModel updatePromotion(UUID actorId, UUID promotionId, String name, PromotionKindEnum kind,
                                          Integer percent, Long amountCents, boolean active) {
        superUserCheck.require(actorId, SUPER_USER_PROMOTIONS);
        PromotionEntity promotion = findPromotion(promotionId);
        String trimmed = name.strip();
        if (promotionRepository.existsByNameIgnoreCaseAndIdNot(trimmed, promotionId)) {
            throw new BillingConflictException("A promotion with that name already exists");
        }
        promotion.setName(trimmed);
        setValue(promotion, kind, percent, amountCents);
        promotion.setActive(active);
        return toModel(promotion);
    }

    @Transactional(readOnly = true)
    public List<AccountPromotionModel> accountPromotions(UUID accountId) {
        accountService.findAccount(accountId);
        return toModels(accountPromotionRepository.findAllByAccountIdOrderByCreatedAtAsc(accountId));
    }

    /**
     * Every account's promotions, by account number, optionally only one promotion's. With current, only those
     * covering this month; otherwise ended and future ones too.
     */
    @Transactional(readOnly = true)
    public List<AccountPromotionModel> allAccountPromotions(UUID promotionId, boolean current,
                                                            ApprovalStatusEnum status) {
        String thisMonth = YearMonth.now(zone).toString();
        return toModels(accountPromotionRepository.findAll().stream()
                .filter(given -> promotionId == null || given.getPromotion().getId().equals(promotionId))
                .filter(given -> status == null || given.getStatus() == status)
                .filter(given -> !current || given.covers(thisMonth))
                .sorted(Comparator.comparing((AccountPromotionEntity given) -> given.getAccount().getAccountNumber())
                        .thenComparing(AccountPromotionEntity::getCreatedAt))
                .toList());
    }

    /**
     * Starts this month when no start is given, and runs until ended when no end is given. Approved at once when a
     * super user gives it; otherwise it waits for one.
     */
    @Transactional
    public AccountPromotionModel givePromotion(UUID accountId, UUID promotionId, String startsPeriod,
                                              String endsPeriod, UUID createdBy) {
        PromotionEntity promotion = findPromotion(promotionId);
        if (!promotion.isActive()) throw new BillingConflictException("That promotion is no longer offered");
        String starts = startsPeriod == null ? YearMonth.now(zone).toString() : period(startsPeriod);
        AccountPromotionEntity given = new AccountPromotionEntity();
        given.setAccount(accountService.findAccount(accountId));
        given.setPromotion(promotion);
        given.setStartsPeriod(starts);
        given.setEndsPeriod(end(starts, endsPeriod));
        given.setCreatedBy(createdBy);
        given.setCreatedAt(Instant.now());
        if (superUserCheck.isSuperUser(createdBy)) {
            given.setStatus(ApprovalStatusEnum.APPROVED);
            given.setApprovedBy(createdBy);
            given.setApprovedAt(given.getCreatedAt());
        }
        return toModels(List.of(accountPromotionRepository.save(given))).getFirst();
    }

    /**
     * Sets or clears the last month an account gets the promotion. An admin can end an approved one sooner, but only
     * a super user can make it last longer or run until ended.
     */
    @Transactional
    public AccountPromotionModel setEnd(UUID actorId, UUID accountPromotionId, String endsPeriod) {
        AccountPromotionEntity given = findGiven(accountPromotionId);
        if (given.getStatus() == ApprovalStatusEnum.REJECTED) {
            throw new BillingConflictException("A rejected promotion can't be changed");
        }
        String ends = end(given.getStartsPeriod(), endsPeriod);
        String before = given.getEndsPeriod();
        boolean longer = before != null && (ends == null || ends.compareTo(before) > 0);
        if (given.getStatus() == ApprovalStatusEnum.APPROVED && longer) {
            superUserCheck.require(actorId, "Only a super user can make a promotion last longer");
        }
        given.setEndsPeriod(ends);
        return toModels(List.of(given)).getFirst();
    }

    @Transactional
    public AccountPromotionModel approve(UUID accountPromotionId, String note, UUID actorId) {
        return review(accountPromotionId, ApprovalStatusEnum.APPROVED, note, actorId);
    }

    @Transactional
    public AccountPromotionModel reject(UUID accountPromotionId, String note, UUID actorId) {
        return review(accountPromotionId, ApprovalStatusEnum.REJECTED, note, actorId);
    }

    private AccountPromotionModel review(UUID accountPromotionId, ApprovalStatusEnum status, String note,
                                         UUID actorId) {
        superUserCheck.require(actorId, SUPER_USER_APPROVAL);
        AccountPromotionEntity given = findGiven(accountPromotionId);
        if (given.getStatus() != ApprovalStatusEnum.PENDING) {
            throw new BillingConflictException("This promotion was already approved or rejected");
        }
        given.setStatus(status);
        given.setApprovedBy(actorId);
        given.setApprovedAt(Instant.now());
        given.setReviewNote(note == null || note.isBlank() ? null : note.strip());
        return toModels(List.of(given)).getFirst();
    }

    private AccountPromotionEntity findGiven(UUID accountPromotionId) {
        return accountPromotionRepository.findById(accountPromotionId)
                .orElseThrow(() -> new BillingNotFoundException("No such account promotion"));
    }

    private static void setValue(PromotionEntity promotion, PromotionKindEnum kind, Integer percent,
                                 Long amountCents) {
        if (kind == PromotionKindEnum.PERCENT && (percent == null || percent < 1 || percent > MAX_PERCENT)) {
            throw new BillingConflictException("A percentage promotion needs a percent from 1 to 100");
        }
        if (kind == PromotionKindEnum.FIXED && (amountCents == null || amountCents <= 0)) {
            throw new BillingConflictException("A fixed promotion needs an amount more than zero");
        }
        promotion.setKind(kind);
        promotion.setPercent(kind == PromotionKindEnum.PERCENT ? percent : null);
        promotion.setAmountCents(kind == PromotionKindEnum.FIXED ? amountCents : null);
    }

    private static String end(String starts, String endsPeriod) {
        if (endsPeriod == null) return null;
        String ends = period(endsPeriod);
        if (ends.compareTo(starts) < 0) throw new BillingConflictException("The end month is before the start month");
        return ends;
    }

    private static String period(String text) {
        try {
            return YearMonth.parse(text.strip()).toString();
        } catch (DateTimeParseException e) {
            throw new BillingConflictException("Months are written like 2026-12");
        }
    }

    private PromotionEntity findPromotion(UUID promotionId) {
        return promotionRepository.findById(promotionId)
                .orElseThrow(() -> new BillingNotFoundException("No such promotion"));
    }

    static PromotionModel toModel(PromotionEntity promotion) {
        return PromotionModelImmtbl.builder()
                .id(promotion.getId())
                .name(promotion.getName())
                .kind(promotion.getKind())
                .percent(Optional.ofNullable(promotion.getPercent()))
                .amountCents(Optional.ofNullable(promotion.getAmountCents()))
                .isActive(promotion.isActive())
                .build();
    }

    /** With each account's current house name and what each promotion has taken off so far. */
    private List<AccountPromotionModel> toModels(List<AccountPromotionEntity> given) {
        if (given.isEmpty()) return List.of();
        Map<UUID, Long> discounted = new HashMap<>();
        for (Object[] row : adjustmentRepository.discountsByAccountPromotion(InvoiceStatusEnum.VOID)) {
            discounted.put((UUID) row[0], ((Number) row[1]).longValue());
        }
        Map<UUID, String> houseNames = houseRepository.findAllById(given.stream()
                        .map(g -> g.getAccount().getHouseId()).distinct().toList()).stream()
                .collect(Collectors.toMap(HouseEntity::getId, HouseEntity::getName));
        return given.stream()
                .map(g -> toModel(g,
                        houseNames.getOrDefault(g.getAccount().getHouseId(), g.getAccount().getHouseName()),
                        discounted.getOrDefault(g.getId(), 0L)))
                .toList();
    }

    private static AccountPromotionModel toModel(AccountPromotionEntity given, String houseName, long discountedCents) {
        return AccountPromotionModelImmtbl.builder()
                .id(given.getId())
                .accountId(given.getAccount().getId())
                .accountNumber(given.getAccount().getAccountNumber())
                .houseName(houseName)
                .discountedCents(discountedCents)
                .promotion(toModel(given.getPromotion()))
                .startsPeriod(given.getStartsPeriod())
                .endsPeriod(Optional.ofNullable(given.getEndsPeriod()))
                .createdBy(Optional.ofNullable(given.getCreatedBy()))
                .status(given.getStatus())
                .approvedBy(Optional.ofNullable(given.getApprovedBy()))
                .approvedAt(Optional.ofNullable(given.getApprovedAt()))
                .reviewNote(Optional.ofNullable(given.getReviewNote()))
                .createdAt(given.getCreatedAt())
                .build();
    }
}
