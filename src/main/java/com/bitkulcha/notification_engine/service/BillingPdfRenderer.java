package com.bitkulcha.notification_engine.service;

import com.bitkulcha.notification_engine.domain.model.AdjustmentModel;
import com.bitkulcha.notification_engine.domain.model.BillingAccountModel;
import com.bitkulcha.notification_engine.domain.model.InvoiceModel;
import com.bitkulcha.notification_engine.domain.model.StatementModel;
import com.bitkulcha.notification_engine.domain.model.UserModel;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/** Lays out invoices and statements as A4 PDFs. Not tax invoices: the business isn't VAT registered. */
@Component
public class BillingPdfRenderer {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH);
    private static final float MARGIN = 50;
    private static final float LINE = 15;

    private final BillingBusiness business;

    public BillingPdfRenderer(BillingBusiness business) {
        this.business = business;
    }

    public byte[] invoice(InvoiceModel invoice, List<AdjustmentModel> adjustments, BillingAccountModel account,
                          List<UserModel> owners, List<String> address) {
        return render(writer -> {
            header(writer, "INVOICE");
            writer.pair("Invoice number", invoice.getNumber());
            writer.pair("Invoice date", invoice.getIssuedOn().format(DAY));
            writer.pair("Due date", invoice.getDueOn().format(DAY));
            writer.pair("Account number", account.getAccountNumber());
            writer.gap();
            customer(writer, account, owners, address);
            writer.gap();
            writer.bold("Description", "Amount");
            writer.row(invoice.getPlanName() + " plan, " + YearMonth.parse(invoice.getPeriod()).format(MONTH),
                    money(invoice.getAmountCents()));
            for (AdjustmentModel adjustment : adjustments) {
                writer.row(adjustment.getDescription(), money(-adjustment.getAmountCents()));
            }
            long due = invoice.getAmountCents() - invoice.getAdjustmentCents();
            writer.rule();
            writer.bold(adjustments.isEmpty() ? "Total" : "Total due", money(due));
            if (invoice.getPaidCents() > 0) {
                writer.row("Paid", money(invoice.getPaidCents()));
                writer.bold("Still due", money(due - invoice.getPaidCents()));
            }
            writer.gap();
            payment(writer, account);
        });
    }

    public byte[] statement(StatementModel statement, List<UserModel> owners, List<String> address) {
        BillingAccountModel account = statement.getAccount();
        return render(writer -> {
            header(writer, "STATEMENT");
            writer.pair("Account number", account.getAccountNumber());
            writer.pair("Period", statement.getFrom().format(DAY) + " to " + statement.getTo().format(DAY));
            writer.gap();
            customer(writer, account, owners, address);
            writer.gap();
            writer.columns(true, "Date", "Description", "Charged", "Paid", "Balance");
            writer.columns(false, "", "Opening balance", "", "", money(statement.getOpeningBalanceCents()));
            for (StatementModel.StatementEntry entry : statement.getEntries()) {
                writer.columns(false, entry.getDate().toString(), entry.getDescription(),
                        entry.getDebitCents() == 0 ? "" : money(entry.getDebitCents()),
                        entry.getCreditCents() == 0 ? "" : money(entry.getCreditCents()),
                        money(entry.getBalanceCents()));
            }
            writer.rule();
            writer.bold(statement.getClosingBalanceCents() < 0 ? "In credit" : "Balance due",
                    money(Math.abs(statement.getClosingBalanceCents())));
            writer.gap();
            payment(writer, account);
        });
    }

    static String money(long cents) {
        return (cents < 0 ? "-R " : "R ") + String.format(Locale.US, "%,.2f", Math.abs(cents) / 100.0);
    }

    private void header(Writer writer, String title) throws IOException {
        writer.title(title);
        writer.bold(business.name(), "");
        for (String line : business.address().split("\\|")) {
            if (!line.isBlank()) writer.text(line.strip());
        }
        if (!business.email().isBlank()) writer.text(business.email());
        if (!business.phone().isBlank()) writer.text(business.phone());
        writer.gap();
    }

    private static void customer(Writer writer, BillingAccountModel account, List<UserModel> owners,
                                 List<String> address) throws IOException {
        writer.bold("Billed to", "");
        for (UserModel owner : owners) {
            writer.text(owner.getName() + " " + owner.getSurname() + " (" + owner.getEmail() + ")");
        }
        writer.text("House: " + account.getHouseName());
        for (String line : address) writer.text(line);
    }

    private void payment(Writer writer, BillingAccountModel account) throws IOException {
        writer.bold("How to pay", "");
        writer.text("Pay by EFT and use " + account.getAccountNumber() + " as the reference.");
        if (!business.email().isBlank()) writer.text("Email your proof of payment to " + business.email() + ".");
        if (!business.bankName().isBlank()) writer.text("Bank: " + business.bankName());
        if (!business.bankAccountName().isBlank()) writer.text("Account name: " + business.bankAccountName());
        if (!business.bankAccountNumber().isBlank()) writer.text("Account number: " + business.bankAccountNumber());
        if (!business.bankBranchCode().isBlank()) writer.text("Branch code: " + business.bankBranchCode());
    }

    private static byte[] render(Content content) {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Writer writer = new Writer(document);
            content.write(writer);
            writer.close();
            document.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not make the PDF", e);
        }
    }

    @FunctionalInterface
    private interface Content {
        void write(Writer writer) throws IOException;
    }

    /** Writes lines down the page, starting a new page when one is full. */
    private static final class Writer {
        private static final float DESCRIPTION_LEFT = 75;
        private static final float DESCRIPTION_RIGHT = 265;
        private static final float[] AMOUNT_RIGHT = {340, 420};

        private final PDDocument document;
        private final PDType1Font regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        private final PDType1Font bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
        private final float width = PDRectangle.A4.getWidth() - 2 * MARGIN;
        private PDPageContentStream stream;
        private float y;

        Writer(PDDocument document) throws IOException {
            this.document = document;
            newPage();
        }

        void title(String text) throws IOException {
            write(bold, 18, MARGIN, text);
            y -= LINE * 2;
        }

        void text(String text) throws IOException {
            line(regular, text, "");
        }

        void bold(String left, String right) throws IOException {
            line(bold, left, right);
        }

        void row(String left, String right) throws IOException {
            line(regular, left, right);
        }

        void pair(String label, String value) throws IOException {
            space();
            write(regular, 10, MARGIN, label);
            write(bold, 10, MARGIN + 120, value);
            y -= LINE;
        }

        void columns(boolean heading, String... cells) throws IOException {
            space();
            PDType1Font font = heading ? bold : regular;
            write(font, 9, MARGIN, cells[0]);
            write(font, 9, MARGIN + DESCRIPTION_LEFT, fit(font, cells[1], DESCRIPTION_RIGHT - DESCRIPTION_LEFT));
            for (int i = 2; i < cells.length; i++) {
                float right = i - 2 < AMOUNT_RIGHT.length ? AMOUNT_RIGHT[i - 2] : width;
                write(font, 9, MARGIN + right - widthOf(font, 9, cells[i]), cells[i]);
            }
            y -= LINE;
        }

        void rule() throws IOException {
            space();
            stream.moveTo(MARGIN, y + 10);
            stream.lineTo(MARGIN + width, y + 10);
            stream.stroke();
        }

        void gap() {
            y -= LINE;
        }

        void close() throws IOException {
            stream.close();
        }

        private void line(PDType1Font font, String left, String right) throws IOException {
            space();
            write(font, 10, MARGIN, left);
            if (!right.isEmpty()) write(font, 10, MARGIN + width - widthOf(font, 10, right), right);
            y -= LINE;
        }

        private void space() throws IOException {
            if (y < MARGIN + LINE) newPage();
        }

        private void newPage() throws IOException {
            if (stream != null) stream.close();
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            stream = new PDPageContentStream(document, page);
            y = PDRectangle.A4.getHeight() - MARGIN;
        }

        private void write(PDType1Font font, float size, float x, String text) throws IOException {
            stream.beginText();
            stream.setFont(font, size);
            stream.newLineAtOffset(x, y);
            stream.showText(printable(font, text));
            stream.endText();
        }

        private float widthOf(PDType1Font font, float size, String text) throws IOException {
            return font.getStringWidth(printable(font, text)) / 1000 * size;
        }

        private String fit(PDType1Font font, String text, float max) throws IOException {
            String fitted = printable(font, text);
            while (fitted.length() > 3 && font.getStringWidth(fitted) / 1000 * 9 > max) {
                fitted = fitted.substring(0, fitted.length() - 4) + "...";
            }
            return fitted;
        }

        private static String printable(PDType1Font font, String text) {
            StringBuilder out = new StringBuilder();
            for (char c : text.toCharArray()) {
                try {
                    font.encode(String.valueOf(c));
                    out.append(c);
                } catch (IllegalArgumentException | IOException e) {
                    out.append('?');
                }
            }
            return out.toString();
        }
    }
}
