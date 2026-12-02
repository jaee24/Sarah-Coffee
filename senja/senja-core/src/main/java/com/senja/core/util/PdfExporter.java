package com.senja.core.util;

import java.io.File;
import java.io.IOException;
import java.util.List;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;

/** Pembuat laporan PDF sederhana: kop + tabel + ringkasan. */
public final class PdfExporter {

    private static final float MARGIN = 40f;
    private static final float ROW_H  = 16f;
    private static final float HEAD_H = 18f;
    private static final float FONT_S = 9f;

    private PdfExporter() {}

    public static void export(String judul, String subjudul,
                              List<String> headers, List<List<String>> rows,
                              List<String> ringkasan, File file) throws IOException {

        // lebar kolom proporsional dengan isi terpanjang tiap kolom
        int n = headers.size();
        int[] maxLen = new int[n];
        for (int j = 0; j < n; j++) maxLen[j] = Math.max(headers.get(j).length(), 5);
        for (List<String> row : rows)
            for (int j = 0; j < n; j++) {
                String s = (row.size() > j && row.get(j) != null) ? row.get(j) : "";
                maxLen[j] = Math.max(maxLen[j], Math.max(s.length(), 5));
            }

        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            PDPageContentStream cs = new PDPageContentStream(doc, page);
            float[] xs = posisiKolom(page.getMediaBox().getWidth(), maxLen);

            float y = tulisKop(cs, judul, subjudul);
            y = tulisKepalaTabel(cs, headers, xs, y);

            for (List<String> row : rows) {
                if (y - ROW_H < MARGIN) {              // pindah halaman baru
                    cs.close();
                    PDPage p2 = new PDPage(PDRectangle.A4);
                    doc.addPage(p2);
                    cs = new PDPageContentStream(doc, p2);
                    y = tulisKop(cs, judul, subjudul);
                    y = tulisKepalaTabel(cs, headers, xs, y);
                }
                y = tulisBaris(cs, row, xs, y);
            }

            if (ringkasan != null && !ringkasan.isEmpty()) {
                y -= 12f;
                for (String line : ringkasan) {
                    if (y - ROW_H < MARGIN) {
                        cs.close();
                        PDPage p2 = new PDPage(PDRectangle.A4);
                        doc.addPage(p2);
                        cs = new PDPageContentStream(doc, p2);
                        y = tulisKop(cs, judul, subjudul);
                    }
                    tulisTeks(cs, bersihkan(line), xs[0], y - ROW_H + 5, FONT_S, true, false, Float.MAX_VALUE);
                    y -= ROW_H;
                }
            }
            cs.close();
            doc.save(file.getAbsolutePath());
        }
    }

    /* ---------------- internal ---------------- */

    private static float[] posisiKolom(float lebarHalaman, int[] maxLen) {
        float tabelW = lebarHalaman - 2 * MARGIN;
        int total = 0;
        for (int l : maxLen) total += l;
        float[] xs = new float[maxLen.length + 1];
        xs[0] = MARGIN;
        float x = MARGIN;
        for (int j = 0; j < maxLen.length - 1; j++) {
            x += tabelW * maxLen[j] / total;
            xs[j + 1] = x;
        }
        xs[maxLen.length] = MARGIN + tabelW;
        return xs;
    }

    private static float tulisKop(PDPageContentStream cs, String judul, String subjudul) throws IOException {
        float y = 795f;
        tulisTeks(cs, bersihkan(judul), MARGIN, y, 16f, true, false, Float.MAX_VALUE);
        y -= 18f;
        if (subjudul != null && !subjudul.isEmpty()) {
            tulisTeks(cs, bersihkan(subjudul), MARGIN, y, 10f, false, false, Float.MAX_VALUE);
            y -= 16f;
        }
        return y - 6f;
    }

    private static float tulisKepalaTabel(PDPageContentStream cs, List<String> headers, float[] xs, float y) throws IOException {
        cs.setNonStrokingColor(230, 230, 230);
        cs.addRect(xs[0], y - HEAD_H, xs[xs.length - 1] - xs[0], HEAD_H);
        cs.fill();
        for (int j = 0; j < headers.size(); j++)
            tulisTeks(cs, bersihkan(headers.get(j)), xs[j] + 4, y - HEAD_H + 5, FONT_S, true, false, xs[j + 1] - 4);
        return y - HEAD_H;
    }

    private static float tulisBaris(PDPageContentStream cs, List<String> row, float[] xs, float y) throws IOException {
        cs.setStrokingColor(210, 210, 210);
        cs.moveTo(xs[0], y - ROW_H);
        cs.lineTo(xs[xs.length - 1], y - ROW_H);
        cs.stroke();
        for (int j = 0; j < xs.length - 1; j++) {
            String s = bersihkan(row.size() > j ? row.get(j) : "");
            boolean kanan = (j == xs.length - 2);   // kolom terakhir (Total) rata kanan
            tulisTeks(cs, s, xs[j] + 4, y - ROW_H + 5, FONT_S, false, kanan, xs[j + 1] - 6);
        }
        return y - ROW_H;
    }

    private static void tulisTeks(PDPageContentStream cs, String s, float x, float y,
                                  float size, boolean bold, boolean rataKanan, float batasKanan) throws IOException {
        if (s == null || s.isEmpty()) return;
        PDType1Font font = bold ? PDType1Font.HELVETICA_BOLD : PDType1Font.HELVETICA;
        float teksW = font.getStringWidth(s) / 1000f * size;
        if (teksW > batasKanan - x) {
            s = potong(s, batasKanan - x, font, size);
            teksW = font.getStringWidth(s) / 1000f * size;
        }
        float xx = rataKanan ? batasKanan - teksW : x;
        cs.setNonStrokingColor(30, 30, 30);
        cs.beginText();
        cs.setFont(font, size);
        cs.newLineAtOffset(xx, y);
        cs.showText(s);
        cs.endText();
    }

    private static String potong(String s, float maxW, PDType1Font font, float size) throws IOException {
        while (s.length() > 1 && font.getStringWidth(s + "...") / 1000f * size > maxW)
            s = s.substring(0, s.length() - 1);
        return s + "...";
    }

    private static String bersihkan(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray())
            b.append(c >= 0x20 && c <= 0xFF ? c : '?');
        return b.toString();
    }
}