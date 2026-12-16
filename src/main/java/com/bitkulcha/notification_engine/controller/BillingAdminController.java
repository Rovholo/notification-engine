package com.bitkulcha.notification_engine.controller;

import com.bitkulcha.notification_engine.api.BillingAccountsApi;
import com.bitkulcha.notification_engine.api.BillingBankStatementsApi;
import com.bitkulcha.notification_engine.api.BillingInvoicesApi;
import com.bitkulcha.notification_engine.api.BillingPlansApi;
import com.bitkulcha.notification_engine.api.BillingPromotionsApi;
import com.bitkulcha.notification_engine.api.BillingWaiversApi;
import com.bitkulcha.notification_engine.domain.enums.ApprovalStatusEnum;
import com.bitkulcha.notification_engine.domain.enums.BankLineStatusEnum;
import com.bitkulcha.notification_engine.domain.enums.BillingAccountStatusEnum;
import com.bitkulcha.notification_engine.domain.enums.PaymentSourceEnum;
import com.bitkulcha.notification_engine.domain.enums.PromotionKindEnum;
import com.bitkulcha.notification_engine.domain.model.AccountPromotionModel;
import com.bitkulcha.notification_engine.domain.model.AdjustmentModel;
import com.bitkulcha.notification_engine.domain.model.BankImportModel;
import com.bitkulcha.notification_engine.domain.model.BankLineModel;
import com.bitkulcha.notification_engine.domain.model.BillingAccountModel;
import com.bitkulcha.notification_engine.domain.model.BillingPlanModel;
import com.bitkulcha.notification_engine.domain.model.InvoiceModel;
import com.bitkulcha.notification_engine.domain.model.PaymentModel;
import com.bitkulcha.notification_engine.domain.model.PromotionModel;
import com.bitkulcha.notification_engine.domain.model.StatementModel;
import com.bitkulcha.notification_engine.domain.model.WaiverModel;
import com.bitkulcha.notification_engine.model.BillingAccountDetailsDto;
import com.bitkulcha.notification_engine.model.BillingAccountDto;
import com.bitkulcha.notification_engine.model.BillingAccountPromotionDto;
import com.bitkulcha.notification_engine.model.BillingAccountStatusDto;
import com.bitkulcha.notification_engine.model.BillingAdjustmentDto;
import com.bitkulcha.notification_engine.model.BillingAdjustmentKindDto;
import com.bitkulcha.notification_engine.model.BillingApprovalStatusDto;
import com.bitkulcha.notification_engine.model.BillingAssignLineRequestDto;
import com.bitkulcha.notification_engine.model.BillingBankImportDto;
import com.bitkulcha.notification_engine.model.BillingBankLineDto;
import com.bitkulcha.notification_engine.model.BillingBankLineStatusDto;
import com.bitkulcha.notification_engine.model.BillingEmailSentDto;
import com.bitkulcha.notification_engine.model.BillingGivePromotionRequestDto;
import com.bitkulcha.notification_engine.model.BillingInvoiceDto;
import com.bitkulcha.notification_engine.model.BillingInvoiceRunDto;
import com.bitkulcha.notification_engine.model.BillingInvoiceStatusDto;
import com.bitkulcha.notification_engine.model.BillingOpenAccountRequestDto;
import com.bitkulcha.notification_engine.model.BillingPaymentDto;
import com.bitkulcha.notification_engine.model.BillingPaymentRequestDto;
import com.bitkulcha.notification_engine.model.BillingPaymentSourceDto;
import com.bitkulcha.notification_engine.model.BillingPlanDto;
import com.bitkulcha.notification_engine.model.BillingPlanRequestDto;
import com.bitkulcha.notification_engine.model.BillingPromotionDto;
import com.bitkulcha.notification_engine.model.BillingPromotionEndRequestDto;
import com.bitkulcha.notification_engine.model.BillingPromotionKindDto;
import com.bitkulcha.notification_engine.model.BillingPromotionRequestDto;
import com.bitkulcha.notification_engine.model.BillingReviewRequestDto;
import com.bitkulcha.notification_engine.model.BillingStatementDto;
import com.bitkulcha.notification_engine.model.BillingStatementEntryDto;
import com.bitkulcha.notification_engine.model.BillingUpdateAccountRequestDto;
import com.bitkulcha.notification_engine.model.BillingWaiveRequestDto;
import com.bitkulcha.notification_engine.model.BillingWaiverDto;
import com.bitkulcha.notification_engine.service.BankStatementImportService;
import com.bitkulcha.notification_engine.service.BillingAccountService;
import com.bitkulcha.notification_engine.service.BillingDocumentService;
import com.bitkulcha.notification_engine.service.BillingEmailService;
import com.bitkulcha.notification_engine.service.BillingPlanService;
import com.bitkulcha.notification_engine.service.InvoiceAdjustmentService;
import com.bitkulcha.notification_engine.service.InvoiceRunService;
import com.bitkulcha.notification_engine.service.PromotionService;
import com.bitkulcha.notification_engine.service.StatementService;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@RestController
public class BillingAdminController implements BillingPlansApi, BillingAccountsApi, BillingInvoicesApi,
        BillingPromotionsApi, BillingWaiversApi, BillingBankStatementsApi {

    private final BillingPlanService planService;
    private final BillingAccountService accountService;
    private final StatementService statementService;
    private final InvoiceRunService invoiceRunService;
    private final BillingDocumentService documentService;
    private final BankStatementImportService importService;
    private final PromotionService promotionService;
    private final InvoiceAdjustmentService adjustmentService;
    private final BillingEmailService emailService;

    public BillingAdminController(BillingPlanService planService, BillingAccountService accountService,
                                  StatementService statementService, InvoiceRunService invoiceRunService,
                                  BillingDocumentService documentService, BankStatementImportService importService,
                                  PromotionService promotionService, InvoiceAdjustmentService adjustmentService,
                                  BillingEmailService emailService) {
        this.emailService = emailService;
        this.promotionService = promotionService;
        this.adjustmentService = adjustmentService;
        this.importService = importService;
        this.planService = planService;
        this.accountService = accountService;
        this.statementService = statementService;
        this.invoiceRunService = invoiceRunService;
        this.documentService = documentService;
    }

    @Override
    public ResponseEntity<List<BillingPlanDto>> billingListPlans() {
        return ResponseEntity.ok(planService.listPlans().stream().map(BillingAdminController::toPlan).toList());
    }

    @Override
    public ResponseEntity<BillingPlanDto> billingCreatePlan(BillingPlanRequestDto request) {
        BillingPlanModel plan = planService.createPlan(request.getName(), request.getMonthlyAmountCents());
        return ResponseEntity.status(HttpStatus.CREATED).body(toPlan(plan));
    }

    @Override
    public ResponseEntity<BillingPlanDto> billingUpdatePlan(UUID planId, BillingPlanRequestDto request) {
        boolean active = request.getActive() == null || request.getActive();
        return ResponseEntity.ok(toPlan(planService.updatePlan(planId, request.getName(),
                request.getMonthlyAmountCents(), active)));
    }

    @Override
    public ResponseEntity<List<BillingAccountDto>> billingListAccounts() {
        return ResponseEntity.ok(accountService.listAccounts().stream()
                .map(BillingAdminController::toAccount).toList());
    }

    @Override
    public ResponseEntity<BillingAccountDto> billingOpenAccount(BillingOpenAccountRequestDto request) {
        BillingAccountModel account = accountService.openAccount(request.getHouseId(), request.getPlanId());
        return ResponseEntity.status(HttpStatus.CREATED).body(toAccount(account));
    }

    @Override
    public ResponseEntity<BillingAccountDetailsDto> billingGetAccount(UUID accountId) {
        return ResponseEntity.ok(new BillingAccountDetailsDto(
                toAccount(accountService.getAccount(accountId)),
                accountService.invoices(accountId).stream().map(BillingAdminController::toInvoice).toList(),
                accountService.payments(accountId).stream().map(BillingAdminController::toPayment).toList())
                .adjustments(adjustmentService.forAccount(accountId).stream()
                        .map(BillingAdminController::toAdjustment).toList()));
    }

    @Override
    public ResponseEntity<BillingAccountDto> billingUpdateAccount(UUID accountId,
                                                                  BillingUpdateAccountRequestDto request) {
        BillingAccountStatusEnum status = request.getStatus() == null ? null
                : BillingAccountStatusEnum.valueOf(request.getStatus().name());
        return ResponseEntity.ok(toAccount(accountService.updateAccount(accountId, request.getPlanId(), status)));
    }

    @Override
    public ResponseEntity<BillingPaymentDto> billingRecordPayment(UUID accountId, BillingPaymentRequestDto request) {
        PaymentModel payment = accountService.recordPayment(accountId, request.getAmountCents(),
                request.getReceivedOn(), PaymentSourceEnum.MANUAL, request.getReference(), request.getNote(),
                currentUserId());
        return ResponseEntity.status(HttpStatus.CREATED).body(toPayment(payment));
    }

    @Override
    public ResponseEntity<BillingStatementDto> billingGetStatement(UUID accountId, LocalDate from, LocalDate to) {
        StatementModel statement = statementService.statement(accountId, from, to);
        return ResponseEntity.ok(new BillingStatementDto(toAccount(statement.getAccount()), statement.getFrom(),
                statement.getTo(), statement.getOpeningBalanceCents(),
                statement.getEntries().stream().map(entry -> new BillingStatementEntryDto(entry.getDate(),
                        entry.getDescription(), entry.getDebitCents(), entry.getCreditCents(),
                        entry.getBalanceCents())).toList(),
                statement.getClosingBalanceCents()));
    }

    @Override
    public ResponseEntity<Resource> billingGetStatementPdf(UUID accountId, LocalDate from, LocalDate to) {
        String accountNumber = accountService.getAccount(accountId).getAccountNumber();
        String name = BillingDocumentService.statementFileName(accountNumber, to);
        return pdf(documentService.statementPdf(accountId, from, to), name);
    }

    @Override
    public ResponseEntity<Resource> billingGetHouseStatementPdf(UUID houseId, LocalDate from, LocalDate to) {
        BillingAccountModel account = accountService.accountForHouse(houseId);
        return pdf(documentService.statementPdf(account.getId(), from, to),
                BillingDocumentService.statementFileName(account.getAccountNumber(), to));
    }

    @Override
    public ResponseEntity<Resource> billingGetInvoicePdf(UUID invoiceId) {
        String name = BillingDocumentService.invoiceFileName(accountService.getInvoice(invoiceId).getNumber());
        return pdf(documentService.invoicePdf(invoiceId), name);
    }

    @Override
    public ResponseEntity<BillingEmailSentDto> billingEmailInvoice(UUID invoiceId) {
        return ResponseEntity.ok(new BillingEmailSentDto(emailService.emailInvoice(invoiceId)));
    }

    @Override
    public ResponseEntity<BillingEmailSentDto> billingEmailStatement(UUID accountId, LocalDate from, LocalDate to) {
        return ResponseEntity.ok(new BillingEmailSentDto(emailService.emailStatement(accountId, from, to)));
    }

    @Override
    public ResponseEntity<BillingInvoiceDto> billingVoidInvoice(UUID invoiceId) {
        return ResponseEntity.ok(toInvoice(accountService.voidInvoice(invoiceId)));
    }

    @Override
    public ResponseEntity<BillingInvoiceRunDto> billingCreateInvoiceRun() {
        return ResponseEntity.ok(new BillingInvoiceRunDto(invoiceRunService.runNow()));
    }

    @Override
    public ResponseEntity<List<BillingPromotionDto>> billingListPromotions() {
        return ResponseEntity.ok(promotionService.promotions().stream()
                .map(BillingAdminController::toPromotion).toList());
    }

    @Override
    public ResponseEntity<BillingPromotionDto> billingCreatePromotion(BillingPromotionRequestDto request) {
        PromotionModel promotion = promotionService.createPromotion(currentUserId(), request.getName(),
                PromotionKindEnum.valueOf(request.getKind().name()), request.getPercent(), request.getAmountCents());
        return ResponseEntity.status(HttpStatus.CREATED).body(toPromotion(promotion));
    }

    @Override
    public ResponseEntity<BillingPromotionDto> billingUpdatePromotion(UUID promotionId,
                                                                      BillingPromotionRequestDto request) {
        boolean active = request.getActive() == null || request.getActive();
        return ResponseEntity.ok(toPromotion(promotionService.updatePromotion(currentUserId(), promotionId,
                request.getName(),
                PromotionKindEnum.valueOf(request.getKind().name()), request.getPercent(), request.getAmountCents(),
                active)));
    }

    @Override
    public ResponseEntity<List<BillingAccountPromotionDto>> billingListAccountPromotions(UUID accountId) {
        return ResponseEntity.ok(promotionService.accountPromotions(accountId).stream()
                .map(BillingAdminController::toAccountPromotion).toList());
    }

    @Override
    public ResponseEntity<List<BillingAccountPromotionDto>> billingListAllAccountPromotions(
            UUID promotionId, Boolean current, BillingApprovalStatusDto status) {
        ApprovalStatusEnum wanted = status == null ? null : ApprovalStatusEnum.valueOf(status.name());
        return ResponseEntity.ok(promotionService.allAccountPromotions(promotionId, current == null || current, wanted)
                .stream().map(BillingAdminController::toAccountPromotion).toList());
    }

    @Override
    public ResponseEntity<BillingAccountPromotionDto> billingApproveAccountPromotion(UUID accountPromotionId,
                                                                                     BillingReviewRequestDto request) {
        return ResponseEntity.ok(toAccountPromotion(promotionService.approve(accountPromotionId, request.getNote(),
                currentUserId())));
    }

    @Override
    public ResponseEntity<BillingAccountPromotionDto> billingRejectAccountPromotion(UUID accountPromotionId,
                                                                                    BillingReviewRequestDto request) {
        return ResponseEntity.ok(toAccountPromotion(promotionService.reject(accountPromotionId, request.getNote(),
                currentUserId())));
    }

    @Override
    public ResponseEntity<List<BillingWaiverDto>> billingListWaivers(BillingApprovalStatusDto status) {
        ApprovalStatusEnum wanted = status == null ? ApprovalStatusEnum.PENDING
                : ApprovalStatusEnum.valueOf(status.name());
        return ResponseEntity.ok(adjustmentService.waivers(wanted).stream()
                .map(BillingAdminController::toWaiver).toList());
    }

    @Override
    public ResponseEntity<BillingWaiverDto> billingApproveWaiver(UUID waiverId, BillingReviewRequestDto request) {
        return ResponseEntity.ok(toWaiver(adjustmentService.approveWaiver(waiverId, request.getNote(),
                currentUserId())));
    }

    @Override
    public ResponseEntity<BillingWaiverDto> billingRejectWaiver(UUID waiverId, BillingReviewRequestDto request) {
        return ResponseEntity.ok(toWaiver(adjustmentService.rejectWaiver(waiverId, request.getNote(),
                currentUserId())));
    }

    @Override
    public ResponseEntity<BillingAccountPromotionDto> billingGiveAccountPromotion(
            UUID accountId, BillingGivePromotionRequestDto request) {
        AccountPromotionModel given = promotionService.givePromotion(accountId, request.getPromotionId(),
                request.getStartsPeriod(), request.getEndsPeriod(), currentUserId());
        return ResponseEntity.status(HttpStatus.CREATED).body(toAccountPromotion(given));
    }

    @Override
    public ResponseEntity<BillingAccountPromotionDto> billingSetAccountPromotionEnd(
            UUID accountPromotionId, BillingPromotionEndRequestDto request) {
        return ResponseEntity.ok(toAccountPromotion(promotionService.setEnd(currentUserId(), accountPromotionId,
                request.getEndsPeriod())));
    }

    @Override
    public ResponseEntity<BillingWaiverDto> billingWaiveInvoice(UUID invoiceId, BillingWaiveRequestDto request) {
        return ResponseEntity.ok(toWaiver(adjustmentService.waive(invoiceId, request.getAmountCents(),
                request.getReason(), currentUserId())));
    }

    @Override
    public ResponseEntity<List<BillingBankImportDto>> billingListBankStatements() {
        return ResponseEntity.ok(importService.imports().stream().map(BillingAdminController::toImport).toList());
    }

    @Override
    public ResponseEntity<BillingBankImportDto> billingImportBankStatement(MultipartFile file) {
        BankImportModel statement = importService.importStatement(file.getOriginalFilename(), bytes(file),
                currentUserId());
        return ResponseEntity.status(HttpStatus.CREATED).body(toImport(statement));
    }

    @Override
    public ResponseEntity<List<BillingBankLineDto>> billingListBankLines(BillingBankLineStatusDto status) {
        BankLineStatusEnum wanted = status == null ? BankLineStatusEnum.UNMATCHED
                : BankLineStatusEnum.valueOf(status.name());
        return ResponseEntity.ok(importService.lines(wanted).stream().map(BillingAdminController::toLine).toList());
    }

    @Override
    public ResponseEntity<BillingBankLineDto> billingAssignBankLine(UUID lineId, BillingAssignLineRequestDto request) {
        return ResponseEntity.ok(toLine(importService.assign(lineId, request.getAccountId(), currentUserId())));
    }

    @Override
    public ResponseEntity<BillingBankLineDto> billingIgnoreBankLine(UUID lineId) {
        return ResponseEntity.ok(toLine(importService.ignore(lineId, currentUserId())));
    }

    private static byte[] bytes(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read the upload", e);
        }
    }

    private static BillingPromotionDto toPromotion(PromotionModel promotion) {
        return new BillingPromotionDto(promotion.getId().toString(), promotion.getName(),
                BillingPromotionKindDto.fromValue(promotion.getKind().name()), promotion.isActive())
                .percent(promotion.getPercent().orElse(null))
                .amountCents(promotion.getAmountCents().orElse(null));
    }

    private static BillingAccountPromotionDto toAccountPromotion(AccountPromotionModel given) {
        return new BillingAccountPromotionDto(given.getId().toString(), toPromotion(given.getPromotion()),
                given.getStartsPeriod(), given.getCreatedAt().atOffset(ZoneOffset.UTC))
                .status(BillingApprovalStatusDto.fromValue(given.getStatus().name()))
                .approvedBy(given.getApprovedBy().map(UUID::toString).orElse(null))
                .approvedAt(given.getApprovedAt().map(t -> t.atOffset(ZoneOffset.UTC)).orElse(null))
                .reviewNote(given.getReviewNote().orElse(null))
                .accountId(given.getAccountId().toString())
                .accountNumber(given.getAccountNumber())
                .houseName(given.getHouseName())
                .discountedCents(given.getDiscountedCents())
                .endsPeriod(given.getEndsPeriod().orElse(null))
                .createdBy(given.getCreatedBy().map(UUID::toString).orElse(null));
    }

    private static BillingWaiverDto toWaiver(WaiverModel waiver) {
        return new BillingWaiverDto(waiver.getId().toString(), waiver.getInvoiceId().toString(),
                waiver.getInvoiceNumber(), waiver.getAccountNumber(), waiver.getReason(),
                BillingApprovalStatusDto.fromValue(waiver.getStatus().name()),
                waiver.getRequestedAt().atOffset(ZoneOffset.UTC))
                .amountCents(waiver.getAmountCents().orElse(null))
                .appliedCents(waiver.getAppliedCents().orElse(null))
                .requestedBy(waiver.getRequestedBy().map(UUID::toString).orElse(null))
                .reviewedBy(waiver.getReviewedBy().map(UUID::toString).orElse(null))
                .reviewedAt(waiver.getReviewedAt().map(t -> t.atOffset(ZoneOffset.UTC)).orElse(null))
                .reviewNote(waiver.getReviewNote().orElse(null));
    }

    private static BillingAdjustmentDto toAdjustment(AdjustmentModel adjustment) {
        return new BillingAdjustmentDto(adjustment.getId().toString(), adjustment.getInvoiceId().toString(),
                adjustment.getInvoiceNumber(), BillingAdjustmentKindDto.fromValue(adjustment.getKind().name()),
                adjustment.getDescription(), adjustment.getAmountCents(), adjustment.getAppliedOn())
                .createdBy(adjustment.getCreatedBy().map(UUID::toString).orElse(null));
    }

    private static BillingBankImportDto toImport(BankImportModel statement) {
        return new BillingBankImportDto(statement.getId().toString(), statement.getFileName(),
                statement.getUploadedAt().atOffset(ZoneOffset.UTC), statement.getCredits(), statement.getMatched(),
                statement.getUnmatched(), statement.getDuplicates());
    }

    private static BillingBankLineDto toLine(BankLineModel line) {
        return new BillingBankLineDto(line.getId().toString(), line.getImportId().toString(), line.getDate(),
                line.getAmountCents(), line.getDescription(),
                BillingBankLineStatusDto.fromValue(line.getStatus().name()))
                .accountNumber(line.getAccountNumber().orElse(null))
                .paymentId(line.getPaymentId().map(UUID::toString).orElse(null));
    }

    private static ResponseEntity<Resource> pdf(byte[] content, String fileName) {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(fileName).build().toString())
                .body(new ByteArrayResource(content));
    }

    private static UUID currentUserId() {
        return (UUID) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
    }

    private static BillingPlanDto toPlan(BillingPlanModel plan) {
        return new BillingPlanDto(plan.getId().toString(), plan.getName(), plan.getMonthlyAmountCents(),
                plan.isActive());
    }

    static BillingAccountDto toAccount(BillingAccountModel account) {
        return new BillingAccountDto(account.getId().toString(), account.getAccountNumber(),
                account.getHouseId().toString(), account.getHouseName(), toPlan(account.getPlan()),
                BillingAccountStatusDto.fromValue(account.getStatus().name()),
                account.getOpenedAt().atOffset(ZoneOffset.UTC), account.getBalanceCents(),
                account.getOverdueCents())
                .adjustedCents(account.getAdjustedCents())
                .updatedBy(account.getUpdatedBy().map(UUID::toString).orElse(null))
                .updatedAt(account.getUpdatedAt().map(t -> t.atOffset(ZoneOffset.UTC)).orElse(null));
    }

    private static BillingInvoiceDto toInvoice(InvoiceModel invoice) {
        return new BillingInvoiceDto(invoice.getId().toString(), invoice.getAccountNumber(), invoice.getNumber(),
                invoice.getPeriod(), invoice.getPlanName(), invoice.getAmountCents(), invoice.getPaidCents(),
                invoice.getIssuedOn(), invoice.getDueOn(),
                BillingInvoiceStatusDto.fromValue(invoice.getStatus().name()))
                .emailedAt(invoice.getEmailedAt().map(t -> t.atOffset(ZoneOffset.UTC)).orElse(null))
                .adjustmentCents(invoice.getAdjustmentCents())
                .dueCents(invoice.getAmountCents() - invoice.getAdjustmentCents());
    }

    private static BillingPaymentDto toPayment(PaymentModel payment) {
        return new BillingPaymentDto(payment.getId().toString(), payment.getAmountCents(), payment.getReceivedOn(),
                BillingPaymentSourceDto.fromValue(payment.getSource().name()),
                payment.getRecordedAt().atOffset(ZoneOffset.UTC))
                .reference(payment.getReference().orElse(null))
                .note(payment.getNote().orElse(null))
                .recordedBy(payment.getRecordedBy().map(UUID::toString).orElse(null));
    }
}
