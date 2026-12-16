package com.bitkulcha.notification_engine.service;

import com.bitkulcha.notification_engine.domain.enums.BankLineStatusEnum;
import com.bitkulcha.notification_engine.domain.enums.PaymentSourceEnum;
import com.bitkulcha.notification_engine.domain.model.BankImportModel;
import com.bitkulcha.notification_engine.domain.model.BankImportModelImmtbl;
import com.bitkulcha.notification_engine.domain.model.BankLineModel;
import com.bitkulcha.notification_engine.domain.model.BankLineModelImmtbl;
import com.bitkulcha.notification_engine.domain.model.PaymentModel;
import com.bitkulcha.notification_engine.exception.BillingConflictException;
import com.bitkulcha.notification_engine.exception.BillingNotFoundException;
import com.bitkulcha.notification_engine.repository.BankStatementImportRepository;
import com.bitkulcha.notification_engine.repository.BankStatementLineRepository;
import com.bitkulcha.notification_engine.repository.BillingAccountRepository;
import com.bitkulcha.notification_engine.repository.PaymentRepository;
import com.bitkulcha.notification_engine.repository.entity.BankStatementImportEntity;
import com.bitkulcha.notification_engine.repository.entity.BankStatementLineEntity;
import com.bitkulcha.notification_engine.repository.entity.BillingAccountEntity;
import com.bitkulcha.notification_engine.repository.entity.PaymentEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Takes the money coming in from an FNB statement. A line whose description has exactly one known account number,
 * the customer's payment reference, is credited to that account. The rest wait for an admin to assign or ignore them.
 * A line already taken from an earlier upload is skipped, so the same statement can be uploaded again safely.
 */
@Service
public class BankStatementImportService {

    private static final Pattern ACCOUNT_REFERENCE = Pattern.compile("HQ[\\s-]?(\\d{6})", Pattern.CASE_INSENSITIVE);
    static final int MAX_DESCRIPTION = 500;
    static final int MAX_REFERENCE = 255;

    private final FnbStatementParser parser;
    private final BankStatementImportRepository importRepository;
    private final BankStatementLineRepository lineRepository;
    private final BillingAccountRepository accountRepository;
    private final BillingAccountService accountService;
    private final PaymentRepository paymentRepository;

    public BankStatementImportService(FnbStatementParser parser, BankStatementImportRepository importRepository,
                                      BankStatementLineRepository lineRepository,
                                      BillingAccountRepository accountRepository,
                                      BillingAccountService accountService, PaymentRepository paymentRepository) {
        this.parser = parser;
        this.importRepository = importRepository;
        this.lineRepository = lineRepository;
        this.accountRepository = accountRepository;
        this.accountService = accountService;
        this.paymentRepository = paymentRepository;
    }

    @Transactional
    public BankImportModel importStatement(String fileName, byte[] csv, UUID uploadedBy) {
        List<FnbStatementParser.Transaction> transactions = parser.parse(csv);
        BankStatementImportEntity statement = new BankStatementImportEntity();
        statement.setFileName(fileName == null || fileName.isBlank() ? "statement.csv" : fileName);
        statement.setUploadedBy(uploadedBy);
        statement.setUploadedAt(Instant.now());
        statement = importRepository.save(statement);

        Map<String, Integer> seen = new HashMap<>();
        for (FnbStatementParser.Transaction transaction : transactions) {
            if (transaction.amountCents() <= 0) continue;
            String key = transaction.date() + "|" + transaction.amountCents() + "|" + transaction.description()
                    + "|" + transaction.balance();
            int occurrence = seen.merge(key, 1, Integer::sum);
            String fingerprint = sha256(key + "|" + occurrence);
            if (lineRepository.existsByFingerprint(fingerprint)) {
                statement.setDuplicates(statement.getDuplicates() + 1);
                continue;
            }
            BankStatementLineEntity line = new BankStatementLineEntity();
            line.setStatementImport(statement);
            line.setLineDate(transaction.date());
            line.setAmountCents(transaction.amountCents());
            line.setDescription(truncate(transaction.description()));
            line.setFingerprint(fingerprint);
            statement.setCredits(statement.getCredits() + 1);
            Optional<BillingAccountEntity> account = referencedAccount(transaction.description());
            if (account.isPresent()) {
                settle(line, account.get(), BankLineStatusEnum.MATCHED, uploadedBy);
                statement.setMatched(statement.getMatched() + 1);
            } else {
                line.setStatus(BankLineStatusEnum.UNMATCHED);
                statement.setUnmatched(statement.getUnmatched() + 1);
            }
            lineRepository.save(line);
        }
        return toModel(statement);
    }

    @Transactional(readOnly = true)
    public List<BankImportModel> imports() {
        return importRepository.findAllByOrderByUploadedAtDesc().stream()
                .map(BankStatementImportService::toModel)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<BankLineModel> lines(BankLineStatusEnum status) {
        return lineRepository.findAllByStatusOrderByLineDateAsc(status).stream()
                .map(BankStatementImportService::toModel)
                .toList();
    }

    /** Credits a line nobody could match, or one that was ignored, to an account. */
    @Transactional
    public BankLineModel assign(UUID lineId, UUID accountId, UUID adminId) {
        BankStatementLineEntity line = findLine(lineId);
        if (line.getStatus() != BankLineStatusEnum.UNMATCHED && line.getStatus() != BankLineStatusEnum.IGNORED) {
            throw new BillingConflictException("This line is already credited to an account");
        }
        BillingAccountEntity account = accountRepository.findById(accountId)
                .orElseThrow(() -> new BillingNotFoundException("No such account"));
        settle(line, account, BankLineStatusEnum.ASSIGNED, adminId);
        line.setReviewedBy(adminId);
        line.setReviewedAt(Instant.now());
        return toModel(line);
    }

    /** For money that isn't a customer's payment, such as a refund or a transfer between own accounts. */
    @Transactional
    public BankLineModel ignore(UUID lineId, UUID adminId) {
        BankStatementLineEntity line = findLine(lineId);
        if (line.getStatus() != BankLineStatusEnum.UNMATCHED) {
            throw new BillingConflictException("Only lines nobody matched can be ignored");
        }
        line.setStatus(BankLineStatusEnum.IGNORED);
        line.setReviewedBy(adminId);
        line.setReviewedAt(Instant.now());
        return toModel(line);
    }

    private void settle(BankStatementLineEntity line, BillingAccountEntity account, BankLineStatusEnum status,
                        UUID recordedBy) {
        line.setAccount(account);
        String reference = line.getDescription().length() > MAX_REFERENCE
                ? line.getDescription().substring(0, MAX_REFERENCE) : line.getDescription();
        PaymentModel payment = accountService.recordPayment(account.getId(), line.getAmountCents(),
                line.getLineDate(), PaymentSourceEnum.BANK_STATEMENT, reference, null, recordedBy);
        line.setPayment(paymentRepository.getReferenceById(payment.getId()));
        line.setStatus(status);
    }

    private Optional<BillingAccountEntity> referencedAccount(String description) {
        Matcher match = ACCOUNT_REFERENCE.matcher(description);
        Set<String> numbers = new HashSet<>();
        while (match.find()) numbers.add("HQ" + match.group(1));
        if (numbers.size() != 1) return Optional.empty();
        return accountRepository.findByAccountNumber(numbers.iterator().next().toUpperCase(Locale.ROOT));
    }

    private BankStatementLineEntity findLine(UUID lineId) {
        return lineRepository.findById(lineId).orElseThrow(() -> new BillingNotFoundException("No such line"));
    }

    private static String truncate(String text) {
        return text.length() > MAX_DESCRIPTION ? text.substring(0, MAX_DESCRIPTION) : text;
    }

    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is missing", e);
        }
    }

    private static BankImportModel toModel(BankStatementImportEntity statement) {
        return BankImportModelImmtbl.builder()
                .id(statement.getId())
                .fileName(statement.getFileName())
                .uploadedAt(statement.getUploadedAt())
                .credits(statement.getCredits())
                .matched(statement.getMatched())
                .unmatched(statement.getUnmatched())
                .duplicates(statement.getDuplicates())
                .build();
    }

    private static BankLineModel toModel(BankStatementLineEntity line) {
        return BankLineModelImmtbl.builder()
                .id(line.getId())
                .importId(line.getStatementImport().getId())
                .date(line.getLineDate())
                .amountCents(line.getAmountCents())
                .description(line.getDescription())
                .status(line.getStatus())
                .accountNumber(Optional.ofNullable(line.getAccount()).map(BillingAccountEntity::getAccountNumber))
                .paymentId(Optional.ofNullable(line.getPayment()).map(PaymentEntity::getId))
                .build();
    }
}
