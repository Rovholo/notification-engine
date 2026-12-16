package com.bitkulcha.notification_engine.service;

import com.bitkulcha.notification_engine.domain.enums.AdjustmentKindEnum;
import com.bitkulcha.notification_engine.domain.enums.ApprovalStatusEnum;
import com.bitkulcha.notification_engine.domain.enums.BankLineStatusEnum;
import com.bitkulcha.notification_engine.domain.enums.BillingAccountStatusEnum;
import com.bitkulcha.notification_engine.domain.enums.InvoiceStatusEnum;
import com.bitkulcha.notification_engine.domain.enums.PaymentSourceEnum;
import com.bitkulcha.notification_engine.domain.enums.PromotionKindEnum;
import com.bitkulcha.notification_engine.domain.model.AccountPromotionModel;
import com.bitkulcha.notification_engine.domain.model.AdjustmentModel;
import com.bitkulcha.notification_engine.domain.model.BankImportModel;
import com.bitkulcha.notification_engine.domain.model.BankLineModel;
import com.bitkulcha.notification_engine.domain.model.BillingAccountModel;
import com.bitkulcha.notification_engine.domain.model.BillingPlanModel;
import com.bitkulcha.notification_engine.domain.model.EmailMessageModel;
import com.bitkulcha.notification_engine.domain.model.InvoiceModel;
import com.bitkulcha.notification_engine.domain.model.PaymentModel;
import com.bitkulcha.notification_engine.domain.model.Role;
import com.bitkulcha.notification_engine.domain.model.StatementModel;
import com.bitkulcha.notification_engine.domain.model.WaiverModel;
import com.bitkulcha.notification_engine.exception.BillingConflictException;
import com.bitkulcha.notification_engine.exception.BillingNotFoundException;
import com.bitkulcha.notification_engine.exception.SuperUserRequiredException;
import com.bitkulcha.notification_engine.repository.HouseRepository;
import com.bitkulcha.notification_engine.repository.UserRepository;
import com.bitkulcha.notification_engine.repository.entity.HouseEntity;
import com.bitkulcha.notification_engine.repository.entity.UserEntity;
import jakarta.persistence.EntityManager;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.mail.MailSendException;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:homeq-billing-test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "billing.zone=Africa/Johannesburg",
        "billing.due-days=7",
        "billing.business.name=HomeQ",
        "billing.business.address=1 Main Road|Cape Town",
        "billing.business.bank-name=FNB",
        "billing.business.bank-account-number=62000000000",
        "billing.business.email=billing@example.com"
})
@Import({BillingPlanService.class, BillingAccountService.class, InvoiceRunService.class, StatementService.class,
        BillingDocumentService.class, BillingPdfRenderer.class, BillingBusiness.class, FnbStatementParser.class,
        BankStatementImportService.class, PromotionService.class,
        InvoiceAdjustmentService.class, SuperUserCheck.class, BillingEmailService.class})
@RecordApplicationEvents
class BillingServiceIntegrationTest {

    private static final YearMonth JANUARY = YearMonth.of(2020, 1);
    private static final YearMonth FEBRUARY = YearMonth.of(2020, 2);

    @Autowired
    private BillingPlanService planService;

    @Autowired
    private BillingAccountService accountService;

    @Autowired
    private InvoiceRunService invoiceRunService;

    @Autowired
    private StatementService statementService;

    @Autowired
    private BillingDocumentService documentService;

    @Autowired
    private BankStatementImportService importService;

    @Autowired
    private PromotionService promotionService;

    @Autowired
    private InvoiceAdjustmentService adjustmentService;

    @Autowired
    private HouseRepository houseRepository;

    @Autowired
    private BillingEmailService billingEmailService;

    @Autowired
    private ApplicationEvents events;

    @MockitoBean
    private EmailService emailService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void plans_haveUniqueNamesAndNewPricesApplyToTheNextInvoice() {
        BillingPlanModel basic = planService.createPlan(" Basic ", 9900);

        assertThat(basic.getName()).isEqualTo("Basic");
        assertThat(basic.isActive()).isTrue();
        assertThatThrownBy(() -> planService.createPlan("basic", 100)).isInstanceOf(BillingConflictException.class);

        planService.createPlan("Premium", 19900);
        assertThatThrownBy(() -> planService.updatePlan(basic.getId(), "Premium", 100, true))
                .isInstanceOf(BillingConflictException.class);
        BillingPlanModel retired = planService.updatePlan(basic.getId(), "Basic", 12900, false);

        assertThat(retired.getMonthlyAmountCents()).isEqualTo(12900);
        assertThat(retired.isActive()).isFalse();
        assertThat(planService.listPlans()).extracting(BillingPlanModel::getName).containsExactly("Basic", "Premium");
        assertThatThrownBy(() -> accountService.openAccount(newHouse("Greenwood Manor"), basic.getId()))
                .isInstanceOf(BillingConflictException.class);
    }

    @Test
    void accounts_getNumbersOncePerHouse_andMonthlyRunsBillOnlyWhatIsMissing() {
        UUID basicId = planService.createPlan("Basic", 9900).getId();
        UUID freeId = planService.createPlan("Free", 0).getId();
        BillingAccountModel greenwood = accountService.openAccount(newHouse("Greenwood Manor"), basicId);
        BillingAccountModel beach = accountService.openAccount(newHouse("Beach House"), basicId);
        BillingAccountModel cottage = accountService.openAccount(newHouse("Cottage"), freeId);
        BillingAccountModel closed = accountService.openAccount(newHouse("Old Flat"), basicId);
        accountService.updateAccount(closed.getId(), null, BillingAccountStatusEnum.CLOSED);
        flush();

        assertThat(greenwood.getAccountNumber()).matches("HQ\\d{6}");
        assertThat(beach.getAccountNumber()).isNotEqualTo(greenwood.getAccountNumber());
        assertThatThrownBy(() -> accountService.openAccount(greenwood.getHouseId(), basicId))
                .isInstanceOf(BillingConflictException.class);

        assertThat(invoiceRunService.run(JANUARY, JANUARY.atDay(1))).isEqualTo(2);
        assertThat(invoiceRunService.run(JANUARY, JANUARY.atDay(1))).isZero();
        flush();

        List<InvoiceModel> invoices = accountService.invoices(greenwood.getId());
        assertThat(invoices).singleElement().satisfies(invoice -> {
            assertThat(invoice.getNumber()).matches("INV-\\d{6}");
            assertThat(invoice.getPeriod()).isEqualTo("2020-01");
            assertThat(invoice.getAmountCents()).isEqualTo(9900);
            assertThat(invoice.getDueOn()).isEqualTo(LocalDate.of(2020, 1, 8));
            assertThat(invoice.getStatus()).isEqualTo(InvoiceStatusEnum.OPEN);
        });
        assertThat(accountService.invoices(cottage.getId())).isEmpty();
        assertThat(accountService.invoices(closed.getId())).isEmpty();
        assertThat(accountService.getAccount(greenwood.getId()).getBalanceCents()).isEqualTo(9900);
        assertThat(accountService.getAccount(greenwood.getId()).getOverdueCents()).isEqualTo(9900);
    }

    @Test
    void payments_payTheOldestInvoicesFirst_creditCarriesForward_andVoidingMovesIt() {
        UUID basicId = planService.createPlan("Basic", 10000).getId();
        BillingAccountModel account = accountService.openAccount(newHouse("Greenwood Manor"), basicId);
        invoiceRunService.run(JANUARY, JANUARY.atDay(1));
        flush();

        accountService.recordPayment(account.getId(), 4000, LocalDate.of(2020, 1, 5), PaymentSourceEnum.MANUAL,
                " " + account.getAccountNumber() + " ", " ", null);
        flush();
        assertThat(accountService.invoices(account.getId())).singleElement().satisfies(invoice -> {
            assertThat(invoice.getPaidCents()).isEqualTo(4000);
            assertThat(invoice.getStatus()).isEqualTo(InvoiceStatusEnum.PARTLY_PAID);
        });
        assertThat(accountService.payments(account.getId())).singleElement().satisfies(payment -> {
            assertThat(payment.getReference()).contains(account.getAccountNumber());
            assertThat(payment.getNote()).isEmpty();
        });

        accountService.recordPayment(account.getId(), 11000, LocalDate.of(2020, 1, 20), PaymentSourceEnum.MANUAL,
                null, null, null);
        invoiceRunService.run(FEBRUARY, FEBRUARY.atDay(1));
        flush();

        List<InvoiceModel> invoices = accountService.invoices(account.getId());
        assertThat(invoices).extracting(InvoiceModel::getStatus)
                .containsExactly(InvoiceStatusEnum.PAID, InvoiceStatusEnum.PARTLY_PAID);
        assertThat(invoices.get(1).getPaidCents()).isEqualTo(5000);
        assertThat(accountService.getAccount(account.getId()).getBalanceCents()).isEqualTo(5000);

        accountService.voidInvoice(invoices.getFirst().getId());
        flush();

        List<InvoiceModel> after = accountService.invoices(account.getId());
        assertThat(after).extracting(InvoiceModel::getStatus)
                .containsExactly(InvoiceStatusEnum.VOID, InvoiceStatusEnum.PAID);
        assertThat(accountService.getAccount(account.getId()).getBalanceCents()).isEqualTo(-5000);
        assertThatThrownBy(() -> accountService.recordPayment(account.getId(), 0, LocalDate.of(2020, 2, 2),
                PaymentSourceEnum.MANUAL, null, null, null)).isInstanceOf(BillingConflictException.class);
    }

    @Test
    void statement_startsFromTheBalanceBeforeIt_andRunsThroughTheDates() {
        UUID basicId = planService.createPlan("Basic", 10000).getId();
        BillingAccountModel account = accountService.openAccount(newHouse("Greenwood Manor"), basicId);
        invoiceRunService.run(JANUARY, JANUARY.atDay(1));
        accountService.recordPayment(account.getId(), 10000, LocalDate.of(2020, 1, 10), PaymentSourceEnum.MANUAL,
                "HQ", null, null);
        invoiceRunService.run(FEBRUARY, FEBRUARY.atDay(1));
        accountService.recordPayment(account.getId(), 3000, LocalDate.of(2020, 2, 3), PaymentSourceEnum.MANUAL,
                null, null, null);
        flush();

        StatementModel statement = statementService.statement(account.getId(), LocalDate.of(2020, 1, 15),
                LocalDate.of(2020, 2, 28));

        assertThat(statement.getOpeningBalanceCents()).isZero();
        assertThat(statement.getEntries()).extracting(StatementModel.StatementEntry::getBalanceCents)
                .containsExactly(10000L, 7000L);
        assertThat(statement.getEntries().getFirst().getDescription()).contains("Basic").contains("February 2020");
        assertThat(statement.getClosingBalanceCents()).isEqualTo(7000);
        assertThatThrownBy(() -> statementService.statement(account.getId(), LocalDate.of(2020, 2, 1),
                LocalDate.of(2020, 1, 1))).isInstanceOf(BillingConflictException.class);
    }

    @Test
    void documents_arePdfs_evenWithNamesTheFontCantShow_andAccountsOutliveTheirHouse() {
        UUID basicId = planService.createPlan("Basic", 10000).getId();
        UUID houseId = newHouse("Zoë's 🏠 Flat");
        BillingAccountModel account = accountService.openAccount(houseId, basicId);
        invoiceRunService.run(JANUARY, JANUARY.atDay(1));
        flush();
        UUID invoiceId = accountService.invoices(account.getId()).getFirst().getId();

        byte[] invoice = documentService.invoicePdf(invoiceId);
        byte[] statement = documentService.statementPdf(account.getId(), JANUARY.atDay(1), FEBRUARY.atEndOfMonth());

        assertThat(new String(invoice, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
        assertThat(new String(statement, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
        assertThat(accountService.accountForHouse(houseId).getId()).isEqualTo(account.getId());
        assertThatThrownBy(() -> accountService.accountForHouse(UUID.randomUUID()))
                .isInstanceOf(BillingNotFoundException.class);

        houseRepository.deleteById(houseId);
        flush();

        assertThat(accountService.listAccounts()).singleElement().satisfies(kept -> {
            assertThat(kept.getHouseName()).isEqualTo("Zoë's 🏠 Flat");
            assertThat(kept.getBalanceCents()).isEqualTo(10000);
        });
        assertThat(documentService.invoicePdf(invoiceId)).isNotEmpty();
    }

    @Test
    void bankStatements_creditTheReferencedAccount_leaveTheRestForReview_andSkipLinesSeenBefore() {
        UUID basicId = planService.createPlan("Basic", 10000).getId();
        BillingAccountModel greenwood = accountService.openAccount(newHouse("Greenwood Manor"), basicId);
        BillingAccountModel beach = accountService.openAccount(newHouse("Beach House"), basicId);
        invoiceRunService.run(JANUARY, JANUARY.atDay(1));
        flush();
        String number = greenwood.getAccountNumber();
        String spaced = "hq " + number.substring(2);
        String csv = header()
                + "2020/01/03,100.00,1.00,\"FNB APP PAYMENT FROM SMITH " + spaced + "\"\n"
                + "2020/01/04,50.00,2.00,UNKNOWN DEPOSIT\n"
                + "2020/01/04,50.00,2.00,UNKNOWN DEPOSIT\n"
                + "2020/01/05,-20.00,1.00,BANK FEES\n"
                + "2020/01/06,30.00,3.00,\"" + number + " AND " + beach.getAccountNumber() + "\"\n";

        BankImportModel first = importService.importStatement("jan.csv", bytes(csv), null);
        flush();

        assertThat(first.getCredits()).isEqualTo(4);
        assertThat(first.getMatched()).isEqualTo(1);
        assertThat(first.getUnmatched()).isEqualTo(3);
        assertThat(accountService.invoices(greenwood.getId())).singleElement()
                .extracting(InvoiceModel::getStatus).isEqualTo(InvoiceStatusEnum.PAID);
        assertThat(accountService.payments(greenwood.getId())).singleElement().satisfies(payment -> {
            assertThat(payment.getSource()).isEqualTo(PaymentSourceEnum.BANK_STATEMENT);
            assertThat(payment.getReference()).get().asString().contains("SMITH");
        });

        BankImportModel again = importService.importStatement("jan-again.csv", bytes(csv), null);
        assertThat(again.getCredits()).isZero();
        assertThat(again.getDuplicates()).isEqualTo(4);

        List<BankLineModel> waiting = importService.lines(BankLineStatusEnum.UNMATCHED);
        assertThat(waiting).extracting(BankLineModel::getAmountCents).containsExactly(5000L, 5000L, 3000L);
        BankLineModel assigned = importService.assign(waiting.getFirst().getId(), beach.getId(), UUID.randomUUID());
        importService.ignore(waiting.get(1).getId(), UUID.randomUUID());
        flush();

        assertThat(assigned.getStatus()).isEqualTo(BankLineStatusEnum.ASSIGNED);
        assertThat(assigned.getAccountNumber()).contains(beach.getAccountNumber());
        assertThat(accountService.getAccount(beach.getId()).getBalanceCents()).isEqualTo(5000);
        assertThatThrownBy(() -> importService.assign(assigned.getId(), greenwood.getId(), null))
                .isInstanceOf(BillingConflictException.class);
        assertThatThrownBy(() -> importService.ignore(waiting.get(1).getId(), null))
                .isInstanceOf(BillingConflictException.class);
        assertThat(importService.lines(BankLineStatusEnum.UNMATCHED)).hasSize(1);
        assertThat(importService.imports()).extracting(BankImportModel::getMatched, BankImportModel::getDuplicates)
                .containsExactlyInAnyOrder(tuple(1, 0),
                        tuple(0, 4));
        assertThatThrownBy(() -> importService.importStatement("x.csv", bytes("a,b\n1,2\n"), null))
                .isInstanceOf(BillingConflictException.class);
    }

    @Test
    void promotions_takeTheirShareOffEachMonthAsLinesOfTheirOwn_andNeverBelowZero() {
        UUID basicId = planService.createPlan("Basic", 14900).getId();
        BillingAccountModel account = accountService.openAccount(newHouse("Greenwood Manor"), basicId);
        UUID launchId = promotionService.createPromotion(superId(), "Launch special", PromotionKindEnum.PERCENT, 50, null).getId();
        UUID loyaltyId = promotionService.createPromotion(superId(), "Loyalty", PromotionKindEnum.FIXED, null, 10000L).getId();
        promotionService.givePromotion(account.getId(), launchId, "2020-01", "2020-01", superId());
        AccountPromotionModel loyalty = promotionService.givePromotion(account.getId(), loyaltyId, "2020-01", null,
                superId());
        flush();

        invoiceRunService.run(JANUARY, JANUARY.atDay(1));
        invoiceRunService.run(FEBRUARY, FEBRUARY.atDay(1));
        promotionService.setEnd(superId(), loyalty.getId(), "2020-02");
        invoiceRunService.run(YearMonth.of(2020, 3), LocalDate.of(2020, 3, 1));
        flush();

        List<InvoiceModel> invoices = accountService.invoices(account.getId());
        assertThat(invoices).extracting(InvoiceModel::getAmountCents).containsExactly(14900L, 14900L, 14900L);
        assertThat(invoices).extracting(InvoiceModel::getAdjustmentCents).containsExactly(14900L, 10000L, 0L);
        assertThat(invoices.getFirst().getStatus()).isEqualTo(InvoiceStatusEnum.PAID);
        assertThat(adjustmentService.forAccount(account.getId()))
                .extracting(AdjustmentModel::getDescription, AdjustmentModel::getAmountCents)
                .containsExactly(tuple("Promotion: Launch special (50%)", 7450L), tuple("Promotion: Loyalty", 7450L),
                        tuple("Promotion: Loyalty", 10000L));
        BillingAccountModel billed = accountService.getAccount(account.getId());
        assertThat(billed.getBalanceCents()).isEqualTo(4900 + 14900);
        assertThat(billed.getAdjustedCents()).isEqualTo(24900);

        StatementModel statement = statementService.statement(account.getId(), FEBRUARY.atDay(1),
                FEBRUARY.atEndOfMonth());
        assertThat(statement.getEntries())
                .extracting(StatementModel.StatementEntry::getDebitCents, StatementModel.StatementEntry::getCreditCents,
                        StatementModel.StatementEntry::getBalanceCents)
                .containsExactly(tuple(14900L, 0L, 14900L), tuple(0L, 10000L, 4900L));
        assertThat(statement.getEntries().get(1).getDescription()).startsWith("Promotion: Loyalty (INV-");
        assertThat(pdfText(documentService.invoicePdf(invoices.getFirst().getId())))
                .contains("Promotion: Launch special (50%)", "-R 74.50", "Total due", "R 0.00");

        assertThatThrownBy(() -> promotionService.createPromotion(superId(), "Bad", PromotionKindEnum.PERCENT, 0, null))
                .isInstanceOf(BillingConflictException.class);
        assertThatThrownBy(() -> promotionService.createPromotion(superId(), "Bad", PromotionKindEnum.FIXED, null, null))
                .isInstanceOf(BillingConflictException.class);
        assertThatThrownBy(() -> promotionService.givePromotion(account.getId(), loyaltyId, "2020-05", "2020-04",
                null)).isInstanceOf(BillingConflictException.class);
        assertThatThrownBy(() -> promotionService.givePromotion(account.getId(), loyaltyId, "2020-13", null, null))
                .isInstanceOf(BillingConflictException.class);
        promotionService.updatePromotion(superId(), launchId, "Launch special", PromotionKindEnum.PERCENT, 50, null, false);
        assertThatThrownBy(() -> promotionService.givePromotion(account.getId(), launchId, null, null, null))
                .isInstanceOf(BillingConflictException.class);
    }

    @Test
    void allAccountPromotions_listEveryAccountsPromotions_withWhatEachHasTakenOff() {
        UUID basicId = planService.createPlan("Basic", 10000).getId();
        BillingAccountModel greenwood = accountService.openAccount(newHouse("Greenwood Manor"), basicId);
        BillingAccountModel beach = accountService.openAccount(newHouse("Beach House"), basicId);
        UUID launchId = promotionService.createPromotion(superId(), "Launch special", PromotionKindEnum.PERCENT, 50, null).getId();
        UUID loyaltyId = promotionService.createPromotion(superId(), "Loyalty", PromotionKindEnum.FIXED, null, 2000L).getId();
        promotionService.givePromotion(greenwood.getId(), launchId, "2020-01", "2020-02", superId());
        promotionService.givePromotion(beach.getId(), loyaltyId, "2020-01", null, superId());
        flush();
        invoiceRunService.run(JANUARY, JANUARY.atDay(1));
        invoiceRunService.run(FEBRUARY, FEBRUARY.atDay(1));
        flush();
        accountService.voidInvoice(accountService.invoices(beach.getId()).getFirst().getId());
        flush();

        List<AccountPromotionModel> all = promotionService.allAccountPromotions(null, false, null);

        assertThat(all).extracting(AccountPromotionModel::getAccountNumber)
                .containsExactly(greenwood.getAccountNumber(), beach.getAccountNumber());
        assertThat(all).extracting(AccountPromotionModel::getHouseName)
                .containsExactly("Greenwood Manor", "Beach House");
        assertThat(all).extracting(AccountPromotionModel::getDiscountedCents).containsExactly(10000L, 2000L);
        assertThat(promotionService.allAccountPromotions(null, true, null)).extracting(AccountPromotionModel::getAccountId)
                .containsExactly(beach.getId());
        assertThat(promotionService.allAccountPromotions(launchId, false, null)).extracting(AccountPromotionModel::getAccountId)
                .containsExactly(greenwood.getId());
        assertThat(promotionService.allAccountPromotions(launchId, true, null)).isEmpty();
    }

    @Test
    void waivers_takeAnAmountOffAnInvoiceAlreadySent_andAPaidOneBecomesCredit() {
        UUID basicId = planService.createPlan("Basic", 10000).getId();
        BillingAccountModel account = accountService.openAccount(newHouse("Greenwood Manor"), basicId);
        invoiceRunService.run(JANUARY, JANUARY.atDay(1));
        accountService.recordPayment(account.getId(), 10000, LocalDate.of(2020, 1, 3), PaymentSourceEnum.MANUAL,
                null, null, null);
        flush();
        UUID invoiceId = accountService.invoices(account.getId()).getFirst().getId();
        UUID superId = superId();

        WaiverModel waiver = adjustmentService.waive(invoiceId, 4000L, " Outage in January ", superId);
        flush();

        assertThat(waiver.getStatus()).isEqualTo(ApprovalStatusEnum.APPROVED);
        assertThat(waiver.getAppliedCents()).contains(4000L);
        InvoiceModel waived = accountService.getInvoice(invoiceId);
        assertThat(waived.getAdjustmentCents()).isEqualTo(4000);
        assertThat(waived.getPaidCents()).isEqualTo(6000);
        assertThat(waived.getStatus()).isEqualTo(InvoiceStatusEnum.PAID);
        assertThat(accountService.getAccount(account.getId()).getBalanceCents()).isEqualTo(-4000);
        assertThat(adjustmentService.forInvoice(invoiceId)).singleElement().satisfies(adjustment -> {
            assertThat(adjustment.getDescription()).isEqualTo("Waived: Outage in January");
            assertThat(adjustment.getKind()).isEqualTo(AdjustmentKindEnum.WAIVER);
            assertThat(adjustment.getCreatedBy()).contains(superId);
        });
        assertThatThrownBy(() -> adjustmentService.waive(invoiceId, 6001L, "Too much", superId))
                .isInstanceOf(BillingConflictException.class);

        assertThat(adjustmentService.waive(invoiceId, null, "Goodwill", superId).getAppliedCents()).contains(6000L);
        flush();
        assertThat(accountService.getAccount(account.getId()).getBalanceCents()).isEqualTo(-10000);
        assertThatThrownBy(() -> adjustmentService.waive(invoiceId, null, "Nothing left", superId))
                .isInstanceOf(BillingConflictException.class);
        accountService.voidInvoice(invoiceId);
        assertThatThrownBy(() -> adjustmentService.waive(invoiceId, 1L, "Voided", superId))
                .isInstanceOf(BillingConflictException.class);
    }

    @Test
    void approvals_adminPromotionsAndWaiversWaitForASuperUser() {
        UUID basicId = planService.createPlan("Basic", 10000).getId();
        BillingAccountModel account = accountService.openAccount(newHouse("Greenwood Manor"), basicId);
        UUID superId = superId();
        UUID adminId = adminId();
        UUID halfId = promotionService.createPromotion(superId, "Half price", PromotionKindEnum.PERCENT, 50, null)
                .getId();
        assertThatThrownBy(() -> promotionService.createPromotion(adminId, "Free", PromotionKindEnum.PERCENT, 100,
                null)).isInstanceOf(SuperUserRequiredException.class);
        assertThatThrownBy(() -> promotionService.updatePromotion(adminId, halfId, "Half price",
                PromotionKindEnum.PERCENT, 100, null, true)).isInstanceOf(SuperUserRequiredException.class);

        AccountPromotionModel asked = promotionService.givePromotion(account.getId(), halfId, "2020-01", "2020-03",
                adminId);
        flush();
        invoiceRunService.run(JANUARY, JANUARY.atDay(1));
        flush();
        assertThat(asked.getStatus()).isEqualTo(ApprovalStatusEnum.PENDING);
        assertThat(accountService.invoices(account.getId()).getFirst().getAdjustmentCents()).isZero();
        assertThat(promotionService.allAccountPromotions(null, false, ApprovalStatusEnum.PENDING))
                .extracting(AccountPromotionModel::getId).containsExactly(asked.getId());
        assertThatThrownBy(() -> promotionService.approve(asked.getId(), null, adminId))
                .isInstanceOf(SuperUserRequiredException.class);

        AccountPromotionModel approved = promotionService.approve(asked.getId(), "Loyal customer", superId);
        flush();
        invoiceRunService.run(FEBRUARY, FEBRUARY.atDay(1));
        flush();
        assertThat(approved.getStatus()).isEqualTo(ApprovalStatusEnum.APPROVED);
        assertThat(approved.getApprovedBy()).contains(superId);
        assertThat(accountService.invoices(account.getId())).extracting(InvoiceModel::getAdjustmentCents)
                .containsExactly(0L, 5000L);
        assertThatThrownBy(() -> promotionService.setEnd(adminId, asked.getId(), "2020-06"))
                .isInstanceOf(SuperUserRequiredException.class);
        assertThatThrownBy(() -> promotionService.setEnd(adminId, asked.getId(), null))
                .isInstanceOf(SuperUserRequiredException.class);
        assertThat(promotionService.setEnd(adminId, asked.getId(), "2020-02").getEndsPeriod()).contains("2020-02");
        AccountPromotionModel refused = promotionService.reject(promotionService.givePromotion(account.getId(),
                halfId, null, null, adminId).getId(), "No", superId);
        assertThat(refused.getStatus()).isEqualTo(ApprovalStatusEnum.REJECTED);
        assertThatThrownBy(() -> promotionService.approve(refused.getId(), null, superId))
                .isInstanceOf(BillingConflictException.class);

        UUID januaryId = accountService.invoices(account.getId()).getFirst().getId();
        WaiverModel pending = adjustmentService.waive(januaryId, 3000L, "Outage", adminId);
        flush();
        assertThat(pending.getStatus()).isEqualTo(ApprovalStatusEnum.PENDING);
        assertThat(pending.getRequestedBy()).contains(adminId);
        assertThat(accountService.getInvoice(januaryId).getAdjustmentCents()).isZero();
        assertThat(adjustmentService.waivers(ApprovalStatusEnum.PENDING)).extracting(WaiverModel::getId)
                .containsExactly(pending.getId());
        assertThatThrownBy(() -> adjustmentService.approveWaiver(pending.getId(), null, adminId))
                .isInstanceOf(SuperUserRequiredException.class);

        WaiverModel done = adjustmentService.approveWaiver(pending.getId(), "Confirmed outage", superId);
        flush();
        assertThat(done.getStatus()).isEqualTo(ApprovalStatusEnum.APPROVED);
        assertThat(done.getReviewedBy()).contains(superId);
        assertThat(accountService.getInvoice(januaryId).getAdjustmentCents()).isEqualTo(3000);

        WaiverModel tooMuch = adjustmentService.waive(januaryId, 7000L, "All of it", adminId);
        adjustmentService.waive(januaryId, 1000L, "Small", superId);
        flush();
        assertThatThrownBy(() -> adjustmentService.approveWaiver(tooMuch.getId(), null, superId))
                .isInstanceOf(BillingConflictException.class);
        assertThat(adjustmentService.rejectWaiver(tooMuch.getId(), "Too much", superId).getStatus())
                .isEqualTo(ApprovalStatusEnum.REJECTED);
        assertThat(accountService.getInvoice(januaryId).getAdjustmentCents()).isEqualTo(4000);
    }

    @Test
    void emails_sendTheInvoiceAndStatementToTheOwners_andMarkTheInvoiceEmailed() {
        UUID basicId = planService.createPlan("Basic", 10000).getId();
        UUID houseId = newHouse("Greenwood Manor");
        BillingAccountModel account = accountService.openAccount(houseId, basicId);
        invoiceRunService.run(FEBRUARY, FEBRUARY.atDay(1));
        flush();
        InvoiceModel invoice = accountService.invoices(account.getId()).getFirst();
        String owner = houseRepository.findById(houseId).orElseThrow().getOwners().iterator().next().getEmail();

        assertThat(events.stream(InvoiceCreatedEvent.class)).extracting(InvoiceCreatedEvent::invoiceId)
                .containsExactly(invoice.getId());
        assertThat(invoice.getEmailedAt()).isEmpty();

        assertThat(billingEmailService.emailInvoice(invoice.getId())).containsExactly(owner);
        flush();

        ArgumentCaptor<EmailMessageModel> sent = ArgumentCaptor.forClass(EmailMessageModel.class);
        verify(emailService).sendEmail(sent.capture());
        EmailMessageModel email = sent.getValue();
        assertThat(email.getTo()).containsExactly(owner);
        assertThat(email.getSubject()).isEqualTo("Your HomeQ invoice " + invoice.getNumber() + " for February 2020");
        assertThat(email.getBody()).contains("Amount due: R 100.00 by 8 February 2020",
                account.getAccountNumber() + " as the reference", "Email your proof of payment to billing@example.com");
        assertThat(email.getAttachments()).extracting(EmailMessageModel.EmailAttachment::getFileName)
                .containsExactly(invoice.getNumber() + ".pdf",
                        "statement-" + account.getAccountNumber() + "-2020-02-01.pdf");
        assertThat(pdfText(email.getAttachments().getFirst().getContent()))
                .contains("Email your proof of payment to billing@example.com");
        assertThat(accountService.getInvoice(invoice.getId()).getEmailedAt()).isPresent();

        assertThat(billingEmailService.emailStatement(account.getId(), JANUARY.atDay(1), FEBRUARY.atEndOfMonth()))
                .containsExactly(owner);
        verify(emailService, times(2)).sendEmail(sent.capture());
        assertThat(sent.getValue().getAttachments()).singleElement()
                .extracting(EmailMessageModel.EmailAttachment::getFileName)
                .isEqualTo("statement-" + account.getAccountNumber() + "-2020-02-29.pdf");
    }

    @Test
    void emails_leaveTheInvoiceNotEmailedWhenSendingFails_andNeedAnOwner() {
        UUID basicId = planService.createPlan("Basic", 10000).getId();
        UUID houseId = newHouse("Greenwood Manor");
        BillingAccountModel account = accountService.openAccount(houseId, basicId);
        invoiceRunService.run(FEBRUARY, FEBRUARY.atDay(1));
        flush();
        UUID invoiceId = accountService.invoices(account.getId()).getFirst().getId();
        doThrow(new MailSendException("Server down")).when(emailService).sendEmail(any());

        assertThatThrownBy(() -> billingEmailService.emailInvoice(invoiceId)).isInstanceOf(MailSendException.class);
        flush();
        assertThat(accountService.getInvoice(invoiceId).getEmailedAt()).isEmpty();

        houseRepository.deleteById(houseId);
        flush();
        assertThatThrownBy(() -> billingEmailService.emailInvoice(invoiceId))
                .isInstanceOf(BillingConflictException.class);
    }

    private static String pdfText(byte[] pdf) {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(document);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String header() {
        return "2,Account,\"Cheque Account\"\nDate,Amount,Balance,Description\n";
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private UUID superId() {
        return userWithRole(Role.SUPER_USER);
    }

    private UUID adminId() {
        return userWithRole(Role.ADMIN);
    }

    private UUID userWithRole(Role role) {
        UserEntity user = new UserEntity();
        user.setName(role.name());
        user.setSurname("Smith");
        user.setEmail(UUID.randomUUID() + "@example.com");
        user.getRoles().add(role);
        return userRepository.save(user).getId();
    }

    private UUID newHouse(String name) {
        UserEntity owner = new UserEntity();
        owner.setName("Alice");
        owner.setSurname("Smith");
        owner.setEmail(UUID.randomUUID() + "@example.com");
        userRepository.save(owner);
        HouseEntity house = new HouseEntity();
        house.setName(name);
        house.getOwners().add(owner);
        return houseRepository.save(house).getId();
    }

    private void flush() {
        entityManager.flush();
        entityManager.clear();
    }
}
