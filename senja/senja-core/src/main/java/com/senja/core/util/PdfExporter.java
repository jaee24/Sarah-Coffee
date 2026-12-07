package com.senja.core.util;

import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;

/**
 * Render daftar baris ekspor halaman Laporan (List<String[]>) menjadi PDF
 * siap cetak: judul, baris label:nilai, judul section, dan tabel (header
 * abu-abu, angka rata kanan, baris TOTAL tebal) + nomor halaman.
 * Bila diberi TandaTangan, di akhir halaman terakhir digambar blok tanda
 * tangan dua kolom (Dibuat oleh / Mengetahui) yang tidak terpotong halaman.
 *
 * Aturan pembacaan baris — sama untuk semua laporan:
 *   baris pertama    -> judul dokumen (tengah, tebal)
 *   semua sel kosong -> jarak antar blok
 *   1 sel terisi     -> judul section (mis. "RINGKASAN", "TREN HARIAN")
 *   2 sel terisi     -> label : nilai (nilai rata kanan)
 *   >= 3 sel terisi  -> tabel; baris pertama blok = header,
 *                       baris berawalan "TOTAL" dicetak tebal
 */
public final class PdfExporter {

    /**
     * Data blok tanda tangan di akhir laporan PDF.
     *   kota           -> kota penerbit laporan (null/kosong -> titik-titik)
     *   tanggal        -> tanggal cetak (dicetak "Kota, 7 Desember 2026")
     *   namaPembuat    -> nama admin yang mengekspor (bawah garis kiri)
     *   namaMengetahui -> nama pemilik; null/kosong -> titik-titik (diisi manual)
     */
    public record TandaTangan(String kota, LocalDate tanggal, String namaPembuat, String namaMengetahui) {}

    private static final float MARGIN  = 40f;   // tepi kiri/kanan/bawah
    private static final float TOP_Y   = 800f;  // titik mulai konten
    private static final float GAP     = 9f;    // jarak antar blok
    private static final float TITLE_S = 14f;   // ukuran judul
    private static final float SECT_S  = 10.5f; // ukuran judul section
    private static final float LV_S    = 9.5f;  // ukuran label:nilai
    private static final float FONT_S  = 9f;    // ukuran isi tabel
    private static final float ROW_H   = 15f;   // tinggi baris tabel
    private static final float HEAD_H  = 17f;   // tinggi header tabel
    private static final float FOOT_S  = 8f;    // ukuran nomor halaman
    private static final float PAD_X   = 6f;    // jarak teks dari tepi kolom
    private static final float MIN_COL = 34f;   // lebar kolom minimum
    private static final String ANGKA  = "-?\\d+([.,]\\d+)?";
    private static final float TT_TINGGI = 130f; // tinggi total blok tanda tangan (tidak boleh terpotong)
    private static final float TT_GARIS  = 170f; // lebar garis tempat tanda tangan
    private static final float TT_SPASI  = 54f;  // ruang kosong untuk coretan tanda tangan

    private static final int KIRI = 0, KANAN = 1, TENGAH = 2;

    /* ---------- blok hasil parsing ---------- */
    private record Gap() {}
    private record Judul(String teks) {}
    private record Section(String teks) {}
    private record LabelNilai(String label, String nilai) {}
    private record Tabel(String[] header, List<String[]> baris) {}

    private final PDDocument doc;
    private PDPageContentStream cs;
    private float lebar;
    private float y;

    private PdfExporter(PDDocument doc) { this.doc = doc; }

    /** Simpan daftar baris (format ekspor halaman Laporan) menjadi file PDF. */
    public static void simpan(File file, List<String[]> rows) throws IOException {
        simpan(file, rows, null);
    }

    /** Simpan menjadi PDF + blok tanda tangan di akhir halaman terakhir. */
    public static void simpan(File file, List<String[]> rows, TandaTangan tt) throws IOException {
        try (PDDocument doc = new PDDocument()) {
            PdfExporter p = new PdfExporter(doc);
            p.halamanBaru();
            p.render(parse(rows));
            if (tt != null) p.gambarTandaTangan(tt);
            if (p.cs != null) { p.cs.close(); p.cs = null; } // wajib: tutup stream sebelum save
            p.footer();
            doc.save(file.getAbsolutePath());
        }
    }

    /* ================= parsing ================= */

    @SuppressWarnings("unchecked")
    private static List<Object> parse(List<String[]> rows) {
        List<Object> blok = new ArrayList<>();
        boolean baris1 = true;
        boolean dalamTabel = false;
        for (String[] r : rows) {
            int isi = 0;
            for (String c : r) if (c != null && !c.isBlank()) isi++;
            if (baris1) { blok.add(new Judul(cell(r, 0))); baris1 = false; continue; }
            if (isi == 0) { if (dalamTabel) { blok.add(new Gap()); dalamTabel = false; } continue; }
            if (isi == 1) {
                if (dalamTabel) { blok.add(new Gap()); dalamTabel = false; }
                blok.add(new Section(cell(r, 0)));
            } else if (isi == 2 && r.length <= 2) {
                if (dalamTabel) { blok.add(new Gap()); dalamTabel = false; }
                blok.add(new LabelNilai(cell(r, 0), cell(r, 1)));
            } else if (!dalamTabel) {
                blok.add(new Tabel(r, new ArrayList<String[]>()));
                dalamTabel = true;
            } else {
                Tabel t = (Tabel) blok.get(blok.size() - 1);
                t.baris().add(r);
            }
        }
        return blok;
    }

    private static String cell(String[] r, int j) {
        return r != null && r.length > j && r[j] != null ? r[j] : "";
    }

    /* ================= render ================= */

    private void render(List<Object> blok) throws IOException {
        float avail = 0; // dihitung per halaman di bawah
        for (Object b : blok) {
            avail = lebar - 2 * MARGIN;
            if (b instanceof Gap) {
                y -= GAP;
            } else if (b instanceof Judul j) {
                butuh(40f);
                tulis(j.teks(), MARGIN, avail, y - TITLE_S, judulFont(), TITLE_S, 0.22f, 0.29f, 0.45f, TENGAH);
                y -= TITLE_S + 10f;
                garis(MARGIN, y, lebar - MARGIN, y, 0.7f, 190, 190, 190);
                y -= 8f;
            } else if (b instanceof Section s) {
                butuh(SECT_S + 8f);
                y -= 4f;
                tulis(s.teks(), MARGIN, avail, y - SECT_S, tebal(), SECT_S, 0.15f, 0.15f, 0.15f, KIRI);
                y -= SECT_S + 4f;
            } else if (b instanceof LabelNilai lv) {
                butuh(LV_S + 5f);
                tulis(lv.label(), MARGIN, avail / 2, y - LV_S, reguler(), LV_S, 0.25f, 0.25f, 0.25f, KIRI);
                tulis(lv.nilai(), lebar - MARGIN, avail / 2, y - LV_S, tebal(), LV_S, 0.10f, 0.10f, 0.10f, KANAN);
                y -= LV_S + 5f;
            } else if (b instanceof Tabel t) {
                gambarTabel(t);
            }
        }
    }

    private void gambarTabel(Tabel t) throws IOException {
        float avail = lebar - 2 * MARGIN;
        int n = t.header().length;
        float[] w = lebarKolom(t, avail);
        boolean[] kanan = new boolean[n];
        for (int j = 0; j < n; j++) kanan[j] = kolomAngka(t, j);
        float[] xs = new float[n + 1];
        xs[0] = MARGIN;
        for (int j = 0; j < n; j++) xs[j + 1] = xs[j] + w[j];

        gambarKepala(t.header(), xs);
        for (String[] r : t.baris()) {
            boolean total = "TOTAL".equalsIgnoreCase(cell(r, 0).trim());
            if (!butuh(ROW_H)) gambarKepala(t.header(), xs);
            gambarBaris(r, xs, kanan, total);
        }
        y -= GAP;
    }

    private void gambarKepala(String[] header, float[] xs) throws IOException {
        butuh(HEAD_H);
        cs.setNonStrokingColor(228, 231, 236);
        cs.addRect(xs[0], y - HEAD_H, xs[xs.length - 1] - xs[0], HEAD_H);
        cs.fill();
        garis(xs[0], y - HEAD_H, xs[xs.length - 1], y - HEAD_H, 0.8f, 60, 60, 60);
        for (int j = 0; j < xs.length - 1; j++)
            tulis(cell(header, j), xs[j] + PAD_X, xs[j + 1] - xs[j] - 2 * PAD_X,
                    y - HEAD_H + 5f, tebal(), FONT_S, 0.05f, 0.05f, 0.05f, KIRI);
        y -= HEAD_H;
    }

    private void gambarBaris(String[] r, float[] xs, boolean[] kanan, boolean total) throws IOException {
        garis(xs[0], y - ROW_H, xs[xs.length - 1], y - ROW_H, 0.4f, 212, 212, 212);
        for (int j = 0; j < xs.length - 1; j++) {
            float wKol = xs[j + 1] - xs[j] - 2 * PAD_X;
            boolean k = kanan[j] && !total;
            float x = k ? xs[j + 1] - PAD_X : xs[j] + PAD_X;
            tulis(cell(r, j), x, wKol, y - ROW_H + 4.5f,
                    total ? tebal() : reguler(), FONT_S, 0.10f, 0.10f, 0.10f, k ? KANAN : KIRI);
        }
        y -= ROW_H;
    }

    private float[] lebarKolom(Tabel t, float avail) throws IOException {
        int n = t.header().length;
        float[] w = new float[n];
        for (int j = 0; j < n; j++) {
            float mx = lebarTeks(cell(t.header(), j), true);
            for (String[] r : t.baris())
                mx = Math.max(mx, lebarTeks(cell(r, j), false));
            w[j] = Math.max(MIN_COL, mx + 2 * PAD_X + 2f); // +2pt slack: hindari epsilon float
        }
        float tot = 0;
        for (float x : w) tot += x;
        if (tot > avail) { float k = avail / tot; for (int j = 0; j < n; j++) w[j] *= k; }
        return w;
    }

    /** kolom j = angka bila semua sel isinya angka murni (baris TOTAL dikecualikan) */
    private static boolean kolomAngka(Tabel t, int j) {
        int cek = 0;
        for (String[] r : t.baris()) {
            String s = cell(r, j).trim();
            if (s.isEmpty() || "TOTAL".equalsIgnoreCase(cell(r, 0).trim())) continue;
            if (!s.matches(ANGKA)) return false;
            cek++;
        }
        return cek > 0;
    }

    /* ================= tanda tangan ================= */

    /**
     * Blok tanda tangan dua kolom di akhir laporan:
     *   kanan-atas : "Kota, 7 Desember 2026"
     *   kiri       : "Dibuat oleh, / Admin" — nama pembuat di bawah garis
     *   kanan      : "Mengetahui, / Pemilik" — nama diisi manual (titik-titik)
     * Kalau sisa ruang halaman kurang, blok pindah ke halaman baru utuh
     * (tidak pernah terpotong).
     */
    private void gambarTandaTangan(TandaTangan tt) throws IOException {
        butuh(TT_TINGGI);   // buka halaman baru bila ruang kurang
        float half = (lebar - 2 * MARGIN) / 2f;
        float gKiri = MARGIN + (half - TT_GARIS) / 2f;
        float gKanan = MARGIN + half + (half - TT_GARIS) / 2f;

        y -= 18f;

        // baris kota + tanggal, rata kanan sejajar kolom "Mengetahui"
        String kota = tt.kota() == null ? "" : tt.kota().trim();
        String barisTanggal = (kota.isEmpty() ? "...................." : kota)
                + ", " + tanggalIndo(tt.tanggal());
        tulis(barisTanggal, lebar - MARGIN, half - 10f, y - LV_S, reguler(), LV_S,
                0.25f, 0.25f, 0.25f, KANAN);
        y -= LV_S + 8f;

        // dua kolom jabatan
        tulis("Dibuat oleh,", gKiri, TT_GARIS, y - LV_S, reguler(), LV_S, 0.25f, 0.25f, 0.25f, TENGAH);
        tulis("Mengetahui,", gKanan, TT_GARIS, y - LV_S, reguler(), LV_S, 0.25f, 0.25f, 0.25f, TENGAH);
        y -= LV_S + 3f;
        tulis("Admin", gKiri, TT_GARIS, y - LV_S, reguler(), LV_S, 0.25f, 0.25f, 0.25f, TENGAH);
        tulis("Pemilik", gKanan, TT_GARIS, y - LV_S, reguler(), LV_S, 0.25f, 0.25f, 0.25f, TENGAH);
        y -= LV_S;

        // ruang kosong untuk coretan tanda tangan, lalu garis
        y -= TT_SPASI;
        garis(gKiri, y, gKiri + TT_GARIS, y, 0.7f, 90, 90, 90);
        garis(gKanan, y, gKanan + TT_GARIS, y, 0.7f, 90, 90, 90);
        y -= 4f;

        // nama di bawah garis (dalam kurung); kosong -> titik-titik diisi manual
        String n1 = tt.namaPembuat() == null ? "" : tt.namaPembuat().trim();
        String n2 = tt.namaMengetahui() == null ? "" : tt.namaMengetahui().trim();
        tulis(n1.isEmpty() ? "( ..................... )" : "( " + n1 + " )",
                gKiri, TT_GARIS, y - LV_S, tebal(), LV_S, 0.10f, 0.10f, 0.10f, TENGAH);
        tulis(n2.isEmpty() ? "( ..................... )" : "( " + n2 + " )",
                gKanan, TT_GARIS, y - LV_S, tebal(), LV_S, 0.10f, 0.10f, 0.10f, TENGAH);
        y -= LV_S + 4f;
    }

    /** "7 Desember 2026" — nama bulan Indonesia, aman untuk font standar PDF. */
    private static String tanggalIndo(LocalDate d) {
        String[] BLN = {"Januari", "Februari", "Maret", "April", "Mei", "Juni", "Juli",
                "Agustus", "September", "Oktober", "November", "Desember"};
        return d.getDayOfMonth() + " " + BLN[d.getMonthValue() - 1] + " " + d.getYear();
    }

    /* ================= primitif ================= */

    private void halamanBaru() throws IOException {
        if (cs != null) cs.close();
        PDPage pg = new PDPage(PDRectangle.A4);
        doc.addPage(pg);
        cs = new PDPageContentStream(doc, pg);
        lebar = pg.getMediaBox().getWidth();
        y = TOP_Y;
    }

    /** true bila ruang cukup; bila penuh -> buka halaman baru dan kembalikan false */
    private boolean butuh(float tinggi) throws IOException {
        if (y - tinggi < MARGIN + 22f) { halamanBaru(); return false; }
        return true;
    }

    private void footer() throws IOException {
        int n = doc.getNumberOfPages();
        int i = 1;
        for (PDPage pg : doc.getPages()) {
            try (PDPageContentStream f = new PDPageContentStream(doc, pg,
                    PDPageContentStream.AppendMode.APPEND, true)) {
                String s = sanitasi("Halaman " + (i++) + " / " + n);
                float w = lebarTeks(s, reguler(), FOOT_S);
                tulisDi(f, s, (pg.getMediaBox().getWidth() - w) / 2f, 16f, reguler(), FOOT_S, 0.55f, 0.55f, 0.55f);
            }
        }
    }

    /**
     * Tulis satu teks. x = titik tambat (kiri/kanan/tengah sesuai align),
     * maksW = lebar maksimum sebelum dipotong dengan "...".
     */
    private void tulis(String s, float x, float maksW, float yy, PDType1Font font, float size,
                       float r, float g, float b, int align) throws IOException {
        String t = potong(s, maksW, font, size);
        if (t.isEmpty()) return;
        float w = lebarTeks(t, font, size);
        float xx = align == KANAN ? x - w : align == TENGAH ? x + (maksW - w) / 2f : x;
        tulisDi(cs, t, xx, yy, font, size, r, g, b);
    }

    private static void tulisDi(PDPageContentStream c, String s, float x, float yy,
                                PDType1Font font, float size, float r, float g, float b) throws IOException {
        if (s == null || s.isEmpty()) return;
        c.setNonStrokingColor(r, g, b);
        c.beginText();
        c.setFont(font, size);
        c.newLineAtOffset(x, yy);
        c.showText(s);
        c.endText();
    }

    private void garis(float x1, float y1, float x2, float y2, float tebal, int r, int g, int b) throws IOException {
        cs.setStrokingColor(r, g, b);
        cs.setLineWidth(tebal);
        cs.moveTo(x1, y1);
        cs.lineTo(x2, y2);
        cs.stroke();
    }

    /** potong teks dengan "..." bila lebih lebar dari maksW */
    private static String potong(String s, float maksW, PDType1Font font, float size) throws IOException {
        if (s == null) return "";
        s = sanitasi(s);
        if (maksW <= 0 || lebarTeks(s, font, size) <= maksW + 0.5f) return s;
        while (s.length() > 1 && lebarTeks(s + "...", font, size) > maksW)
            s = s.substring(0, s.length() - 1);
        return s + "...";
    }

    private float lebarTeks(String s, boolean tebal) throws IOException {
        return lebarTeks(s, tebal ? PDType1Font.HELVETICA_BOLD : PDType1Font.HELVETICA, FONT_S);
    }

    private static float lebarTeks(String s, PDType1Font font, float size) {
        try { return font.getStringWidth(sanitasi(s)) / 1000f * size; }
        catch (IOException e) { return s.length() * size * 0.55f; }
    }

    private static PDType1Font reguler() { return PDType1Font.HELVETICA; }
    private static PDType1Font tebal() { return PDType1Font.HELVETICA_BOLD; }
    private static PDType1Font judulFont() { return PDType1Font.HELVETICA_BOLD; }

    /** buang/ubah karakter yang tidak didukung font standar PDF */
    private static String sanitasi(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            if (c == '\u2013' || c == '\u2014' || c == '\u2212') b.append('-');   // en/em dash, minus
            else if (c == '\u00a0') b.append(' ');
            else if (c == '\u2026') b.append("...");
            else if (c >= 0x20 && c <= 0xFF) b.append(c);
            else b.append('?');
        }
        return b.toString();
    }
}