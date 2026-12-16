package com.bitkulcha.notification_engine.service;

import com.bitkulcha.notification_engine.exception.BillingConflictException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FnbStatementParserTest {

    private final FnbStatementParser parser = new FnbStatementParser();

    @Test
    void parse_skipsTheAccountLinesAboveTheHeader_andReadsQuotedDescriptions() {
        String csv = """
                ﻿2,Account,"Cheque Account : 62000000000"
                3,Statement,"Transaction History"
                Date,Amount,Balance,Description
                2026/12/01,"1,490.00",10000.00,"FNB APP PAYMENT FROM SMITH, HQ000123"
                2026/12/02,-35.50,9964.50,BANK FEES
                2026/12/03,0.10,9964.60,INTEREST
                Closing balance,,,
                """;

        List<FnbStatementParser.Transaction> transactions = parser.parse(csv.getBytes(StandardCharsets.UTF_8));

        assertThat(transactions).hasSize(3);
        assertThat(transactions.getFirst()).isEqualTo(new FnbStatementParser.Transaction(
                LocalDate.of(2026, 12, 1), 149000, "FNB APP PAYMENT FROM SMITH, HQ000123", "10000.00"));
        assertThat(transactions.get(1).amountCents()).isEqualTo(-3550);
        assertThat(transactions.get(2).amountCents()).isEqualTo(10);
    }

    @Test
    void parse_readsTheFnbTransactionHistoryExport_withItsSpacesAfterCommas() {
        String csv = """
                ACCOUNT TRANSACTION HISTORY

                Name:, Test, Customer
                Account:, 62000000000, [Gold Business Account]
                Balance:, 410.00, 400.00

                Date, Amount, Balance, Description
                2026/12/04, -215.56, 410.00, PURCH CLOUD HOSTING 400000******0000
                2026/12/01, 300.00, 625.56, FNB APP PAYMENT FROM   HQ000123  FNB
                2026/11/28, 0.00, 325.56, BIS/INT 1 ON TRUE TIERING = 5.00
                2026/11/28, -9.00, 325.56, #SERVICE FEES
                """;

        List<FnbStatementParser.Transaction> transactions = parser.parse(csv.getBytes(StandardCharsets.UTF_8));

        assertThat(transactions).extracting(FnbStatementParser.Transaction::amountCents)
                .containsExactly(-21556L, 30000L, 0L, -900L);
        assertThat(transactions.get(1)).isEqualTo(new FnbStatementParser.Transaction(
                LocalDate.of(2026, 12, 1), 30000, "FNB APP PAYMENT FROM HQ000123 FNB", "625.56"));
    }

    @Test
    void parse_readsSeparateDebitAndCreditColumns_andJoinsReferenceToDescription() {
        String csv = """
                Date,Description,Reference,Debit,Credit,Balance
                03 Dec 2026,ACB CREDIT,HQ 000777,,250.00,500.00
                04 Dec 2026,DEBIT ORDER,INSURER,100.00,,400.00
                """;

        List<FnbStatementParser.Transaction> transactions = parser.parse(csv.getBytes(StandardCharsets.UTF_8));

        assertThat(transactions).extracting(FnbStatementParser.Transaction::amountCents).containsExactly(25000L, -10000L);
        assertThat(transactions.getFirst().description()).isEqualTo("ACB CREDIT HQ 000777");
        assertThat(transactions.getFirst().date()).isEqualTo(LocalDate.of(2026, 12, 3));
    }

    @Test
    void parse_refusesAFileWithoutTheHeader() {
        assertThatThrownBy(() -> parser.parse("name,email\nAlice,a@b.c\n".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(BillingConflictException.class);
    }
}
