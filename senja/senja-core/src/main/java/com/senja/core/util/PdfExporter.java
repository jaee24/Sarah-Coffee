package com.senja.core.util;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.List;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;

/**
 * Bikin laporan PDF untuk Senja (Sara Coffee).
 * Isi: kop laporan + tabel berhalaman-halaman + blok tanda tangan
 * ("Mengetahui / Hormat Kami" + baris "...., tanggal") di halaman
 * terakhir + nomor halaman.
 *
 * PDFBox 2.0.x
 */
public class PdfExporter {

    // ======================= KONFIGURASI =======================

    /** jarak tepi kiri/kanan/atas/bawah (point) */
    public static final float MARGIN = 40f;
    /** tinggi satu baris tabel */
    private static final float TINGGI_BARIS = 18f;
    private static final float FONT_TABEL = 9f;
    private static final float FONT_JUDUL = 16f;
    private static final float FONT_SUB = 10f;

    // ============================================================
    // 1) BLOK TANDA TANGAN
    // ============================================================

    public static class TandaTangan {
        public String jabatanKiri;
        public String namaKiri;
        public String jabatanKanan;
        public String namaKanan;
        /** baris "kota, tanggal" di atas blok kanan; kotanya titik-titik */
        public String tempatTanggal;

        public TandaTangan() {
            this("Mengetahui,\nPimpinan", "( ......................... )",
                    "Hormat Kami,\nKasir", "( ......................... )");
        }

        public TandaTangan(String jabatanKiri, String namaKiri,
                String jabatanKanan, String namaKanan) {
            this.jabatanKiri = jabatanKiri;
            this.namaKiri = namaKiri;
            this.jabatanKanan = jabatanKanan;
            this.namaKanan = namaKanan;
            this.tempatTanggal = "...., " + tanggalIndonesia();
        }

        // versi cuma 1 tanda tangan (ditaruh di sisi kanan)
        public TandaTangan(String jabatanKanan, String namaKanan) {
            this(null, null, jabatanKanan, namaKanan);
        }

        /** kalo mau atur baris kota+tanggal sendiri (null = ga ditampilin) */
        public TandaTangan(String jabatanKiri, String namaKiri,
                String jabatanKanan, String namaKanan, String tempatTanggal) {
            this(jabatanKiri, namaKiri, jabatanKanan, namaKanan);
            this.tempatTanggal = tempatTanggal;
        }

        private static String tanggalIndonesia() {
            String[] bulan = { "Januari", "Februari", "Maret", "April", "Mei",
                    "Juni", "Juli", "Agustus", "September", "Oktober",
                    "November", "Desember" };
            java.time.LocalDate t = java.time.LocalDate.now();
            return t.getDayOfMonth() + " " + bulan[t.getMonthValue() - 1] + " " + t.getYear();
        }
    }

    /**
     * Nambah blok tanda tangan di halaman TERAKHIR file PDF yang udah jadi.
     * Dipanggil SETELAH method export selesai nulis file-nya.
     * (File pdf-nya jangan lagi kebuka di Adobe/Chrome pas manggil ini,
     * nanti ke-lock di Windows.)
     */
    public static void tambahTandaTangan(File filePdf, TandaTangan ttd) throws IOException {
        File sementara = new File(filePdf.getAbsolutePath() + ".tmp");
        try (PDDocument doc = PDDocument.load(filePdf)) {
            tambahTandaTangan(doc, ttd);
            doc.save(sementara.getAbsolutePath());
        }
        Files.move(sementara.toPath(), filePdf.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    /**
     * Nambah blok tanda tangan di halaman terakhir dokumen yang masih kebuka.
     * Dipanggil dari dalem method export, sebelum doc.close().
     */
    public static void tambahTandaTangan(PDDocument doc, TandaTangan ttd) throws IOException {
        if (ttd == null || doc.getNumberOfPages() == 0) {
            return;
        }
        PDPage halaman = doc.getPage(doc.getNumberOfPages() - 1);
        PDRectangle kotak = halaman.getMediaBox();
        float xKiri = 60f;
        float xKanan = kotak.getWidth() / 2 + 20f;
        float yAtas = 125f; // naikin/turunin angka ini kalo posisinya kurang pas

        try (PDPageContentStream cs = new PDPageContentStream(
                doc, halaman, PDPageContentStream.AppendMode.APPEND, true, true)) {

            // baris "...., 8 Desember 2026" di atas blok kanan (rata kanan)
            if (ttd.tempatTanggal != null && !ttd.tempatTanggal.isEmpty()) {
                String tt = aman(ttd.tempatTanggal);
                float w = PDType1Font.HELVETICA.getStringWidth(tt) / 1000f * 10f;
                cs.beginText();
                cs.setFont(PDType1Font.HELVETICA, 10f);
                cs.newLineAtOffset(xKanan + 170f - w, yAtas);
                cs.showText(tt);
                cs.endText();
                yAtas -= 13f; // dua blok digeser dikit biar rata
            }

            if (ttd.jabatanKiri != null) {
                gambarBlokTtd(cs, xKiri, yAtas, ttd.jabatanKiri, ttd.namaKiri);
            }
            if (ttd.jabatanKanan != null) {
                gambarBlokTtd(cs, xKanan, yAtas, ttd.jabatanKanan, ttd.namaKanan);
            }
        }
    }

    /** method alias: panggilan lama "tambahTangaTangan" tetep jalan */
    public static void tambahTangaTangan(PDDocument doc, TandaTangan ttd) throws IOException {
        tambahTandaTangan(doc, ttd);
    }

    private static void gambarBlokTtd(PDPageContentStream cs, float x, float yAtas,
            String jabatan, String nama) throws IOException {
        float y = yAtas;
        // teks jabatan (boleh multi-baris, dipisah \n)
        for (String baris : jabatan.replace("\r", "").split("\n")) {
            if (!baris.isEmpty()) {
                cs.beginText();
                cs.setFont(PDType1Font.HELVETICA_BOLD, 10f);
                cs.newLineAtOffset(x, y);
                cs.showText(aman(baris));
                cs.endText();
            }
            y -= 13f;
        }
        // ruang kosong buat tanda tangan basah
        float yGaris = y - 55f;
        cs.setLineWidth(0.7f);
        cs.moveTo(x, yGaris);
        cs.lineTo(x + 170f, yGaris);
        cs.stroke();
        // nama di bawah garis
        if (nama != null && !nama.isEmpty()) {
            cs.beginText();
            cs.setFont(PDType1Font.HELVETICA, 10f);
            cs.newLineAtOffset(x, yGaris - 14f);
            cs.showText(aman(nama));
            cs.endText();
        }
    }

    // ============================================================
    // 2) EXPORT LAPORAN GENERIK (kop + tabel + tanda tangan)
    // ============================================================

    /**
     * Bikin laporan PDF sekaligus jadi: judul, subjudul (periode dsb),
     * tabel (otomatis pindah halaman kalo panjang), blok tanda tangan di
     * halaman terakhir, dan nomor halaman "Halaman x dari n".
     *
     * @param filePdf          file tujuan, mis. new File("laporan.pdf")
     * @param judul            judul laporan, mis. "Laporan Penjualan"
     * @param subjudul         info tambahan, mis. "Periode: 1 - 31 Des 2026"
     * @param header           judul kolom tabel
     * @param baris            data; jumlah sel boleh beda, otomatis disamain
     * @param ttd              tanda tangan; null kalo ga mau ada
     * @param lebarKolomBobot  bobot lebar tiap kolom, mis. {1, 3, 2} berarti
     *                         kolom ke-2 tiga kali lebih lebar dari ke-1;
     *                         null = semua kolom sama lebar
     */
    public static File exportLaporan(File filePdf, String judul, String subjudul,
            String[] header, List<String[]> baris, TandaTangan ttd,
            float[] lebarKolomBobot) throws IOException {

        try (PDDocument doc = new PDDocument()) {
            PDRectangle ukuran = PDRectangle.A4;
            float lebarPakai = ukuran.getWidth() - 2 * MARGIN;
            int kolom = header.length;
            float[] lebarKolom = hitungLebarKolom(lebarPakai, kolom, lebarKolomBobot);

            // halaman pertama + kop laporan
            PDPage halaman = new PDPage(ukuran);
            doc.addPage(halaman);
            PDPageContentStream cs = new PDPageContentStream(doc, halaman);
            float y = gambarKop(cs, halaman, judul, subjudul);

            // header tabel
            y = gambarBaris(cs, MARGIN, y, lebarKolom, header, true, false);

            int nomor = 0;
            for (String[] isi : baris) {
                String[] data = samainKolom(isi, kolom);
                boolean zebra = (nomor++ % 2 == 1);
                if (y - TINGGI_BARIS < MARGIN + 30) {
                    // halaman penuh -> bikin halaman baru + ulang header kolom
                    cs.close();
                    halaman = new PDPage(ukuran);
                    doc.addPage(halaman);
                    cs = new PDPageContentStream(doc, halaman);
                    y = halaman.getMediaBox().getUpperRightY() - MARGIN - 10;
                    y = gambarBaris(cs, MARGIN, y, lebarKolom, header, true, false);
                }
                y = gambarBaris(cs, MARGIN, y, lebarKolom, data, zebra, false);
            }
            cs.close();

            // blok tanda tangan di halaman terakhir
            // (kalo sisanya kurang ruang, tambah halaman baru dulu)
            if (ttd != null) {
                if (y < 160f) {
                    doc.addPage(new PDPage(ukuran));
                }
                tambahTandaTangan(doc, ttd);
            }

            // nomor halaman di semua halaman
            gambarNomorHalaman(doc);

            doc.save(filePdf.getAbsolutePath());
            return filePdf;
        }
    }

    /** overload tanpa bobot kolom (semua kolom sama lebar) */
    public static File exportLaporan(File filePdf, String judul, String subjudul,
            String[] header, List<String[]> baris, TandaTangan ttd) throws IOException {
        return exportLaporan(filePdf, judul, subjudul, header, baris, ttd, null);
    }

    // ============================================================
    // 3) HELPER INTERNAL
    // ============================================================

    private static float[] hitungLebarKolom(float lebarPakai, int kolom, float[] bobot) {
        float[] hasil = new float[kolom];
        if (bobot != null && bobot.length == kolom) {
            float total = 0;
            for (float b : bobot) total += b;
            for (int i = 0; i < kolom; i++) hasil[i] = lebarPakai * bobot[i] / total;
        } else {
            for (int i = 0; i < kolom; i++) hasil[i] = lebarPakai / kolom;
        }
        return hasil;
    }

    private static String[] samainKolom(String[] isi, int kolom) {
        String[] data = new String[kolom];
        for (int i = 0; i < kolom; i++) {
            data[i] = (isi != null && i < isi.length && isi[i] != null) ? isi[i] : "";
        }
        return data;
    }

    private static float gambarKop(PDPageContentStream cs, PDPage halaman,
            String judul, String subjudul) throws IOException {
        PDRectangle kotak = halaman.getMediaBox();
        float lebar = kotak.getWidth();
        float y = kotak.getUpperRightY() - MARGIN;

        // judul di tengah
        String j = aman(judul);
        float w = PDType1Font.HELVETICA_BOLD.getStringWidth(j) / 1000f * FONT_JUDUL;
        cs.beginText();
        cs.setFont(PDType1Font.HELVETICA_BOLD, FONT_JUDUL);
        cs.newLineAtOffset((lebar - w) / 2, y);
        cs.showText(j);
        cs.endText();
        y -= 20;

        // subjudul di tengah
        if (subjudul != null && !subjudul.isEmpty()) {
            String s = aman(subjudul);
            w = PDType1Font.HELVETICA.getStringWidth(s) / 1000f * FONT_SUB;
            cs.beginText();
            cs.setFont(PDType1Font.HELVETICA, FONT_SUB);
            cs.newLineAtOffset((lebar - w) / 2, y);
            cs.showText(s);
            cs.endText();
            y -= 16;
        } else {
            y -= 6;
        }

        // garis pemisah
        cs.setLineWidth(1.2f);
        cs.setStrokingColor(0.45f, 0.33f, 0.25f);
        cs.moveTo(MARGIN, y);
        cs.lineTo(lebar - MARGIN, y);
        cs.stroke();
        return y - 18;
    }

    private static float gambarBaris(PDPageContentStream cs, float x, float y,
            float[] lebarKolom, String[] data, boolean header, boolean zebra) throws IOException {

        float lebarTotal = 0;
        for (float l : lebarKolom) lebarTotal += l;

        // warna latar
        if (header) {
            cs.setNonStrokingColor(0.78f, 0.64f, 0.52f); // coklat kopi
        } else if (zebra) {
            cs.setNonStrokingColor(0.96f, 0.94f, 0.91f); // coklat sangat muda
        } else {
            cs.setNonStrokingColor(1, 1, 1);
        }
        cs.addRect(x, y - TINGGI_BARIS, lebarTotal, TINGGI_BARIS);
        cs.fill();

        // garis tepi + pemisah kolom
        cs.setLineWidth(0.5f);
        cs.setStrokingColor(0.72f, 0.62f, 0.55f);
        cs.addRect(x, y - TINGGI_BARIS, lebarTotal, TINGGI_BARIS);
        cs.stroke();
        float bx = x;
        for (int i = 0; i < lebarKolom.length - 1; i++) {
            bx += lebarKolom[i];
            cs.moveTo(bx, y - TINGGI_BARIS);
            cs.lineTo(bx, y);
            cs.stroke();
        }

        // teks sel
        cs.setNonStrokingColor(0, 0, 0);
        PDType1Font font = header ? PDType1Font.HELVETICA_BOLD : PDType1Font.HELVETICA;
        float tx = x + 4;
        for (int i = 0; i < data.length; i++) {
            String t = potong(aman(data[i]), lebarKolom[i] - 8, font, FONT_TABEL);
            cs.beginText();
            cs.setFont(font, FONT_TABEL);
            cs.newLineAtOffset(tx, y - TINGGI_BARIS + 5.5f);
            cs.showText(t);
            cs.endText();
            tx += lebarKolom[i];
        }
        return y - TINGGI_BARIS;
    }

    private static void gambarNomorHalaman(PDDocument doc) throws IOException {
        int jumlah = doc.getNumberOfPages();
        for (int i = 0; i < jumlah; i++) {
            PDPage p = doc.getPage(i);
            String teks = aman("Halaman " + (i + 1) + " dari " + jumlah);
            try (PDPageContentStream cs = new PDPageContentStream(doc, p,
                    PDPageContentStream.AppendMode.APPEND, true, true)) {
                float w = PDType1Font.HELVETICA.getStringWidth(teks) / 1000f * 8f;
                cs.beginText();
                cs.setFont(PDType1Font.HELVETICA, 8f);
                cs.newLineAtOffset((p.getMediaBox().getWidth() - w) / 2, 18f);
                cs.showText(teks);
                cs.endText();
            }
        }
    }

    /** batasi teks biar muat di lebar kolom (tambah "..." kalo kepotong) */
    private static String potong(String teks, float lebarMaks, PDType1Font font, float ukuran) throws IOException {
        if (teks == null || teks.isEmpty()) return "";
        if (font.getStringWidth(teks) / 1000f * ukuran <= lebarMaks) return teks;
        String t = teks;
        while (t.length() > 1 && font.getStringWidth(t + "...") / 1000f * ukuran > lebarMaks) {
            t = t.substring(0, t.length() - 1);
        }
        return t + "...";
    }

    /** bersihin karakter yang ga didukung font standar PDF biar ga error pas showText */
    private static String aman(String teks) {
        if (teks == null) return "";
        StringBuilder sb = new StringBuilder(teks.length());
        for (char c : teks.toCharArray()) {
            if (c >= 32 && c < 127) {
                sb.append(c);
            } else {
                switch (c) {
                    case '\u2013': case '\u2014': sb.append('-'); break; // dash panjang
                    case '\u201C': case '\u201D': sb.append('"'); break;  // kutip
                    case '\u2018': case '\u2019': sb.append('\''); break; // kutip satu
                    case '\u2026': sb.append("..."); break;              // elipsis
                    default: // karakter lain (emote, cina, dll) diapus
                }
            }
        }
        return sb.toString();
    }
}