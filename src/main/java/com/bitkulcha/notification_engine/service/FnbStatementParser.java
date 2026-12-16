package com.bitkulcha.notification_engine.service;

import com.bitkulcha.notification_engine.exception.BillingConflictException;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Reads the transactions out of an FNB online banking CSV export. FNB puts a few account lines above the
 * transactions, so it looks for the header row (Date, Amount, Description and maybe Balance, Reference or separate
 * Debit and Credit columns) and reads every row under it that has a date it understands.
 */
@Component
public class FnbStatementParser {

    public record Transaction(LocalDate date, long amountCents, String description, String balance) {
    }

    private static final List<DateTimeFormatter> DATE_FORMATS = List.of(
            DateTimeFormatter.ofPattern("yyyy/MM/dd"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd"),
            DateTimeFormatter.ofPattern("dd/MM/yyyy"),
            DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("yyyyMMdd"));
    private static final String NOT_FNB = "This doesn't look like an FNB statement CSV: no Date, Amount and "
            + "Description header was found";

    public List<Transaction> parse(byte[] csv) {
        String text = new String(csv, StandardCharsets.UTF_8).replace("﻿", "");
        List<List<String>> rows = text.lines().map(FnbStatementParser::cells).toList();
        int header = -1;
        for (int i = 0; i < rows.size() && header < 0; i++) {
            if (column(rows.get(i), "date") >= 0 && column(rows.get(i), "description") >= 0
                    && (column(rows.get(i), "amount") >= 0 || column(rows.get(i), "credit") >= 0)) {
                header = i;
            }
        }
        if (header < 0) throw new BillingConflictException(NOT_FNB);
        List<String> names = rows.get(header);
        int date = column(names, "date");
        int amount = column(names, "amount");
        int credit = column(names, "credit");
        int debit = column(names, "debit");
        int balance = column(names, "balance");
        List<Integer> textColumns = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            String name = names.get(i).toLowerCase(Locale.ROOT);
            if (name.contains("description") || name.contains("reference") || name.contains("details")) {
                textColumns.add(i);
            }
        }

        List<Transaction> transactions = new ArrayList<>();
        for (List<String> row : rows.subList(header + 1, rows.size())) {
            LocalDate day = date < row.size() ? date(row.get(date)) : null;
            if (day == null) continue;
            Long cents = amount >= 0 ? cents(at(row, amount)) : null;
            if (cents == null && credit >= 0) {
                Long in = cents(at(row, credit));
                Long out = debit >= 0 ? cents(at(row, debit)) : null;
                cents = in != null && in != 0 ? Math.abs(in) : out != null ? -Math.abs(out) : null;
            }
            if (cents == null) continue;
            List<String> parts = new ArrayList<>();
            for (int column : textColumns) {
                String part = at(row, column).strip();
                if (!part.isEmpty() && !parts.contains(part)) parts.add(part);
            }
            String description = String.join(" ", parts).replaceAll("\\s+", " ");
            transactions.add(new Transaction(day, cents, description, balance >= 0 ? at(row, balance).strip() : ""));
        }
        return transactions;
    }

    private static int column(List<String> row, String name) {
        for (int i = 0; i < row.size(); i++) {
            if (row.get(i).strip().toLowerCase(Locale.ROOT).contains(name)) return i;
        }
        return -1;
    }

    private static String at(List<String> row, int column) {
        return column < row.size() ? row.get(column) : "";
    }

    private static LocalDate date(String text) {
        String value = text.strip();
        for (DateTimeFormatter format : DATE_FORMATS) {
            try {
                return LocalDate.parse(value, format);
            } catch (DateTimeParseException ignored) {
                // Try the next format.
            }
        }
        return null;
    }

    private static Long cents(String text) {
        String value = text.replace("R", "").replace(",", "").replace(" ", "").replace(" ", "").strip();
        if (value.isEmpty()) return null;
        try {
            return new BigDecimal(value).movePointRight(2).setScale(0, RoundingMode.UNNECESSARY)
                    .longValueExact();
        } catch (NumberFormatException | ArithmeticException e) {
            return null;
        }
    }

    /** Splits one CSV line, allowing quoted fields with commas and doubled quotes in them. */
    private static List<String> cells(String line) {
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    cell.append('"');
                    i++;
                } else if (c == '"') {
                    quoted = false;
                } else {
                    cell.append(c);
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == ',') {
                cells.add(cell.toString());
                cell.setLength(0);
            } else {
                cell.append(c);
            }
        }
        cells.add(cell.toString());
        return cells;
    }
}
