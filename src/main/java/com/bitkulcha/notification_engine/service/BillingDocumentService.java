package com.bitkulcha.notification_engine.service;

import com.bitkulcha.notification_engine.domain.mapper.EntityModelMapper;
import com.bitkulcha.notification_engine.domain.model.AddressModel;
import com.bitkulcha.notification_engine.domain.model.BillingAccountModel;
import com.bitkulcha.notification_engine.domain.model.InvoiceModel;
import com.bitkulcha.notification_engine.domain.model.StatementModel;
import com.bitkulcha.notification_engine.domain.model.UserModel;
import com.bitkulcha.notification_engine.repository.HouseRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Invoice and statement PDFs, addressed to the house's current owners. */
@Service
public class BillingDocumentService {

    private final BillingAccountService accountService;
    private final StatementService statementService;
    private final HouseRepository houseRepository;
    private final BillingPdfRenderer renderer;
    private final InvoiceAdjustmentService adjustmentService;

    public BillingDocumentService(BillingAccountService accountService, StatementService statementService,
                                  HouseRepository houseRepository, BillingPdfRenderer renderer,
                                  InvoiceAdjustmentService adjustmentService) {
        this.adjustmentService = adjustmentService;
        this.accountService = accountService;
        this.statementService = statementService;
        this.houseRepository = houseRepository;
        this.renderer = renderer;
    }

    public static String invoiceFileName(String invoiceNumber) {
        return invoiceNumber + ".pdf";
    }

    public static String statementFileName(String accountNumber, LocalDate to) {
        return "statement-" + accountNumber + "-" + to + ".pdf";
    }

    @Transactional(readOnly = true)
    public byte[] invoicePdf(UUID invoiceId) {
        InvoiceModel invoice = accountService.getInvoice(invoiceId);
        BillingAccountModel account = accountService.getAccount(invoice.getAccountId());
        return renderer.invoice(invoice, adjustmentService.forInvoice(invoiceId), account,
                owners(account.getHouseId()), address(account.getHouseId()));
    }

    @Transactional(readOnly = true)
    public byte[] statementPdf(UUID accountId, LocalDate from, LocalDate to) {
        StatementModel statement = statementService.statement(accountId, from, to);
        UUID houseId = statement.getAccount().getHouseId();
        return renderer.statement(statement, owners(houseId), address(houseId));
    }

    private List<String> address(UUID houseId) {
        return houseRepository.findById(houseId)
                .flatMap(house -> EntityModelMapper.toModel(house.getAddress()))
                .map(AddressModel::lines)
                .orElse(List.of());
    }

    private List<UserModel> owners(UUID houseId) {
        return houseRepository.findById(houseId)
                .map(house -> house.getOwners().stream()
                        .map(EntityModelMapper::toModel)
                        .sorted(Comparator.comparing(UserModel::getName))
                        .toList())
                .orElse(List.of());
    }
}
