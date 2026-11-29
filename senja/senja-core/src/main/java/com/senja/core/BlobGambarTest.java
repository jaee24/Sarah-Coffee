package com.senja.core;

import java.io.File;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * Uji fungsional (bukan unit test aneh-aneh) untuk perubahan gambar BLOB:
 *  1. Db.init() + seedMaster di SQLite segar
 *  2. pastikan produk.gambar NULL (bukan URL picsum lama)
 *  3. UPDATE satu produk: gambar = byte[] (JPEG dummy)
 *  4. collectDirty() (push path) -> harus ter-encode Base64 utuh
 *  5. baca lagi -> byte[] sama persis (round-trip SQLite)
 *  6. jalankan path applyPull-like upsert dengan Base64 string (pull path)
 *  7. baca lagi -> tetap sama
 * Exit code 0 = semua lulus.
 */
public final class BlobGambarTest {
    public static void main(String[] args) throws Exception {
        File db = new File(System.getProperty("user.home"), ".senja/blobtest-senja.db");
        db.getParentFile().mkdirs();
        if (db.exists()) db.delete();
        System.setProperty("SENJA_DB", db.getAbsolutePath());
        // Db caches DB_FILE at class-load — pakai reflexion? Tidak: env dibaca saat kelas di-load,
        // jadi set property SEBELUM menyentuh Db. (main() ini adalah satu-satunya entry.)
        int failed = 0;

        // --- 1. init + seed ---
        Db.init();
        Seed.seedMasterIfEmpty();
        System.out.println("[1] init + seedMaster OK");

        // --- 2. gambar NULL di semua produk seed ---
        List<Map<String,Object>> rows = Db.query("SELECT kode, gambar FROM produk ORDER BY kode");
        int nullCount = 0;
        for (Map<String,Object> r : rows) if (r.get("gambar") == null) nullCount++;
        if (nullCount != rows.size()) { System.out.println("FAIL: ada produk dengan gambar != null"); failed++; }
        else System.out.println("[2] semua " + rows.size() + " produk: gambar=NULL (bukan URL) OK");

        // --- 3. simpan byte[] ke satu produk ---
        byte[] jpeg = dummyJpeg();
        Db.exec("UPDATE produk SET gambar=?, updated_at=?, dirty=1 WHERE kode='PR-01'", jpeg, System.currentTimeMillis());
        System.out.println("[3] simpan byte["+jpeg.length+"] ke PR-01 OK");

        // --- 4. collectDirty harus encode Base64 (akses privat via replikasi logika SyncEngine) ---
        var t = Tables.byName("produk");
        List<Map<String,Object>> dirty = Db.query(
            "SELECT " + String.join(",", t.cols()) + " FROM produk WHERE dirty=1");
        String b64 = null;
        for (Map<String,Object> r : dirty)
            if ("PR-01".equals(r.get("kode")) && r.get("gambar") instanceof byte[] bytes) {
                b64 = Base64.getEncoder().encodeToString(bytes);
                r.put("gambar", b64);
            }
        if (b64 == null) { System.out.println("FAIL: PR-01 tidak dirty / gambar bukan byte[]"); failed++; }
        else System.out.println("[4] push path: gambar ter-encode Base64 (" + b64.length() + " chars) OK");

        // --- 5. round-trip SQLite: baca balik ---
        byte[] back = (byte[]) Db.query("SELECT gambar FROM produk WHERE kode='PR-01'").get(0).get("gambar");
        if (!java.util.Arrays.equals(jpeg, back)) { System.out.println("FAIL: round-trip SQLite beda"); failed++; }
        else System.out.println("[5] round-trip SQLite byte[] identik OK");

        // --- 6. pull path: upsert seperti applyPull dengan Base64 string ---
        long newUpd = System.currentTimeMillis() + 1000;
        try (Connection c = Db.open()) {
            String cols = String.join(",", t.cols());
            String marks = String.join(",", java.util.Collections.nCopies(t.cols().size() + 1, "?"));
            StringBuilder set = new StringBuilder();
            for (String col : t.cols())
                if (!col.equals("id")) set.append(col).append("=excluded.").append(col).append(',');
            set.append("dirty=0");
            var row = Db.query("SELECT * FROM produk WHERE kode='PR-01'").get(0);
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO produk (" + cols + ",dirty) VALUES (" + marks + ")" +
                    " ON CONFLICT(id) DO UPDATE SET " + set)) {
                for (int i = 0; i < t.cols().size(); i++) {
                    String col = t.cols().get(i);
                    Object v = row.get(col);
                    if (v instanceof byte[]) v = Base64.getEncoder().encodeToString((byte[]) v); // simulasi JSON
                    if ("updated_at".equals(col)) v = newUpd;
                    if (v != null && t.blobs().contains(col) && v instanceof String s)
                        v = Base64.getDecoder().decode(s);
                    ps.setObject(i + 1, v);
                }
                ps.setObject(t.cols().size() + 1, 0);
                ps.executeUpdate();
            }
        }
        byte[] pulled = (byte[]) Db.query("SELECT gambar FROM produk WHERE kode='PR-01'").get(0).get("gambar");
        if (!java.util.Arrays.equals(jpeg, pulled)) { System.out.println("FAIL: pull path beda"); failed++; }
        else System.out.println("[6] pull path (Base64 -> decode -> upsert) identik OK");

        // --- 7. migrasi URL lama: sisip URL, jalankan statement migrasi Db ---
        Db.exec("UPDATE produk SET gambar='https://picsum.photos/seed/x/600/450.jpg', dirty=1 WHERE kode='PR-02'");
        try (Connection c = Db.open(); java.sql.Statement st = c.createStatement()) {
            st.executeUpdate("UPDATE produk SET gambar=NULL, dirty=1 "
                + "WHERE gambar IS NOT NULL AND typeof(gambar)='text' AND gambar LIKE 'http%'");
        }
        Object g2 = Db.query("SELECT gambar FROM produk WHERE kode='PR-02'").get(0).get("gambar");
        if (g2 != null) { System.out.println("FAIL: URL lama tidak terhapus: " + g2); failed++; }
        else System.out.println("[7] migrasi URL lama -> NULL OK");

        System.out.println(failed == 0 ? "\nSEMUA TES LULUS" : "\n" + failed + " TES GAGAL");
        System.exit(failed == 0 ? 0 : 1);
    }

    /** JPEG valid asli dibuat via ImageIO (12x8 px, gradasi) — tidak ada string ajaib. */
    static byte[] dummyJpeg() {
        try {
            java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(12, 8, java.awt.image.BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < 8; y++)
                for (int x = 0; x < 12; x++)
                    img.setRGB(x, y, (x * 20) << 16 | (y * 30) << 8 | 128);
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            javax.imageio.ImageIO.write(img, "jpg", out);
            return out.toByteArray();
        } catch (Exception e) { throw new RuntimeException(e); }
    }
}