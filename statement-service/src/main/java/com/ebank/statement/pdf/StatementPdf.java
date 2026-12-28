package com.ebank.statement.pdf;

import com.ebank.statement.domain.OperationType;
import com.ebank.statement.service.StatementDtos.Detail;
import com.ebank.statement.service.StatementDtos.Line;
import com.ebank.statement.service.StatementDtos.Summary;
import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** PDF d'un releve : titulaire, compte, soldes, totaux et operations du mois. */
@Component
public class StatementPdf {

    private static final Color BLUE = new Color(0x2B, 0x3F, 0xD6);
    private static final Color LIGHT = new Color(0xF1, 0xF3, 0xFA);
    private static final Color GRID = new Color(0xD5, 0xD9, 0xE6);

    private static final Font TITLE = new Font(Font.HELVETICA, 18, Font.BOLD, BLUE);
    private static final Font TEXT = new Font(Font.HELVETICA, 10);
    private static final Font BOLD = new Font(Font.HELVETICA, 10, Font.BOLD);
    private static final Font HEAD = new Font(Font.HELVETICA, 10, Font.BOLD, Color.WHITE);

    private final ZoneId zone;

    public StatementPdf(@Value("${statement.zone:Africa/Casablanca}") ZoneId zone) {
        this.zone = zone;
    }

    public byte[] render(Detail detail, String holder) {
        Summary s = detail.statement();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document document = new Document(PageSize.A4, 40, 40, 45, 45);
        PdfWriter.getInstance(document, out);
        document.addTitle("Relevé de compte " + s.month());
        document.open();
        document.add(new Paragraph("EBank", TITLE));
        document.add(new Paragraph("Relevé de compte, " + monthLabel(s.month()), BOLD));
        document.add(new Paragraph("Titulaire : " + holder, TEXT));
        document.add(new Paragraph(accountLabel(s.accountType()) + " n° " + s.accountId(), TEXT));

        PdfPTable totals = new PdfPTable(4);
        totals.setWidthPercentage(100);
        totals.setSpacingBefore(16);
        totals.setSpacingAfter(16);
        for (String h : new String[]{"Solde d'ouverture", "Total des débits", "Total des crédits", "Solde de clôture"}) {
            totals.addCell(cell(h, TEXT, Element.ALIGN_LEFT, LIGHT));
        }
        for (BigDecimal v : new BigDecimal[]{s.openingBalance(), s.totalDebit(), s.totalCredit(), s.closingBalance()}) {
            totals.addCell(cell(money(v) + " " + s.currency(), BOLD, Element.ALIGN_LEFT, LIGHT));
        }
        document.add(totals);

        PdfPTable table = new PdfPTable(new float[]{2, 5, 2.2f, 2.2f, 2.4f});
        table.setWidthPercentage(100);
        table.setHeaderRows(1);
        String[] headers = {"Date", "Libellé", "Débit", "Crédit", "Solde"};
        for (int i = 0; i < headers.length; i++) {
            table.addCell(cell(headers[i], HEAD, i < 2 ? Element.ALIGN_LEFT : Element.ALIGN_RIGHT, BLUE));
        }
        DateTimeFormatter date = DateTimeFormatter.ofPattern("dd/MM/yyyy").withZone(zone);
        for (Line line : detail.lines()) {
            boolean credit = line.type() == OperationType.CREDIT;
            table.addCell(cell(date.format(line.date()), TEXT, Element.ALIGN_LEFT, null));
            table.addCell(cell(line.description() == null ? "" : line.description(), TEXT, Element.ALIGN_LEFT, null));
            table.addCell(cell(credit ? "" : money(line.amount()), TEXT, Element.ALIGN_RIGHT, null));
            table.addCell(cell(credit ? money(line.amount()) : "", TEXT, Element.ALIGN_RIGHT, null));
            table.addCell(cell(money(line.balanceAfter()), TEXT, Element.ALIGN_RIGHT, null));
        }
        document.add(table);
        document.close();
        return out.toByteArray();
    }

    public static String filename(Summary s) {
        String id = s.accountId().replace("-", "");
        return "releve-" + ("SAVING_ACCOUNT".equals(s.accountType()) ? "epargne" : "courant") + "-"
                + id.substring(Math.max(0, id.length() - 4)) + "-" + s.month() + ".pdf";
    }

    private static PdfPCell cell(String text, Font font, int align, Color background) {
        PdfPCell cell = new PdfPCell(new Phrase(text, font));
        cell.setHorizontalAlignment(align);
        cell.setPadding(6);
        cell.setBorderColor(GRID);
        if (background != null) {
            cell.setBackgroundColor(background);
        }
        return cell;
    }

    static String monthLabel(String month) {
        return YearMonth.parse(month).format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.FRENCH));
    }

    static String accountLabel(String type) {
        return "SAVING_ACCOUNT".equals(type) ? "Compte épargne" : "Compte courant";
    }

    static String money(BigDecimal value) {
        DecimalFormatSymbols symbols = new DecimalFormatSymbols(Locale.ROOT);
        symbols.setGroupingSeparator(' ');
        symbols.setDecimalSeparator(',');
        return new DecimalFormat("#,##0.00", symbols).format(value);
    }
}
