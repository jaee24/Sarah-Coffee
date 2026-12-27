package com.senja.pos;

import com.senja.core.Db;
import javafx.geometry.Pos;
import javafx.print.PrinterJob;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

public final class Struk {
    private Struk() {}

    public static void cetak(Map<String,Object> t,List<Map<String,Object>> det){
        VBox r=build(t,det);
        Scene tmp=new Scene(r);
        tmp.getStylesheets().add(PosApp.cssUrl());
        r.applyCss(); r.layout();
        PrinterJob job=PrinterJob.createPrinterJob();
        if(job==null){ Toast.bad("Tidak ada printer tersedia"); return; }
        if(job.showPrintDialog(PosApp.stage)){
            if(job.printPage(r)){ job.endJob(); Toast.ok("Struk dikirim ke printer"); }
            else Toast.bad("Gagal mencetak struk");
        }
    }

    public static VBox build(Map<String,Object> t,List<Map<String,Object>> det){
        VBox r=new VBox(1);
        r.getStyleClass().add("receipt");
        r.setPrefWidth(300);
        var kasir=Db.query("SELECT nama FROM users WHERE id=?",t.get("user_id"));
        r.getChildren().addAll(
                rc(set("toko_nama","SARA COFFEE"),"rc rc-b rc-c"),
                rcWrap(set("toko_alamat","Jl. Kresek Gandaria, Kresek, Kec. Kresek, Kabupaten Tangerang, Banten 15620")),
                rc(set("toko_telp","0838-9642-5197"),"rc rc-c"),
                rc(set("toko_instagram","Instagram: @saracoffe.id"),"rc rc-c"),
                dash(),
                rrow("No. Transaksi",Ui.str(t.get("kode"))),
                rrow("Tanggal",Ui.fmtDT(Ui.lng(t.get("waktu")))),
                rrow("Kasir",kasir.isEmpty()?"-":Ui.str(kasir.get(0).get("nama"))),
                dash());
        for(var d:det){
            VBox item=new VBox(0);
            item.getChildren().add(rc(Ui.str(d.get("nama"))+" x"+Ui.lng(d.get("qty")),"rc"));
            if(!Ui.str(d.get("opsi")).isBlank())
                item.getChildren().add(rc("  "+Ui.str(d.get("opsi")),"rc"));
            Label pr=rc(Ui.num(Ui.lng(d.get("subtotal"))),"rc");
            pr.setMaxWidth(Double.MAX_VALUE); pr.setAlignment(Pos.CENTER_RIGHT);
            item.getChildren().add(pr);
            r.getChildren().add(item);
        }
        r.getChildren().add(dash());
        r.getChildren().add(rrow("Subtotal",Ui.num(Ui.lng(t.get("subtotal")))));
        if(Ui.lng(t.get("diskon"))>0)
            r.getChildren().add(rrow("Diskon "+Ui.str(t.get("diskon_kode")),"-"+Ui.num(Ui.lng(t.get("diskon")))));
        r.getChildren().add(rrow("TOTAL","Rp "+Ui.num(Ui.lng(t.get("total")))));
        r.getChildren().add(dash());
        r.getChildren().add(rrow("Metode",Ui.str(t.get("metode")).toUpperCase()));
        r.getChildren().add(rrow("Dibayar",Ui.num(Ui.lng(t.get("dibayar")))));
        r.getChildren().add(rrow("Kembali",Ui.num(Ui.lng(t.get("kembalian")))));
        r.getChildren().add(dash());
        r.getChildren().add(rc(set("struk_footer","Terima kasih sudah mampir!"),"rc rc-c"));
        /* no antrian hari transaksi — paling bawah struk */
        r.getChildren().add(dash());
        r.getChildren().add(rc("NO. ANTRIAN "+tglAntrian(Ui.lng(t.get("waktu"))),"rc rc-c"));
        Label na=rc(String.valueOf(noAntrian(t)),"rc rc-b rc-c");
        na.setStyle("-fx-font-size:24px;");
        r.getChildren().add(na);
        return r;
    }

    /** Urutan transaksi ini di antara transaksi lain pada hari yang sama (mulai 1).
     *  Dihitung dari waktu transaksi sehingga tetap benar saat struk dicetak ulang. */
    private static long noAntrian(Map<String,Object> t){
        long w=Ui.lng(t.get("waktu"));
        ZoneId z=ZoneId.systemDefault();
        long awal=Instant.ofEpochMilli(w).atZone(z).toLocalDate().atStartOfDay(z).toInstant().toEpochMilli();
        var rows=Db.query("""
            SELECT COUNT(*) n FROM transaksi
            WHERE is_deleted=0 AND waktu>=? AND (waktu<? OR (waktu=? AND id<=?))""",
                awal,w,w,Ui.str(t.get("id")));
        return Ui.lng(rows.get(0).get("n"));
    }

    /** Tanggal antrian "dd/MM/yyyy" — menegaskan antrian berlaku per hari transaksi. */
    private static String tglAntrian(long ms){
        var d=Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate();
        return String.format("%02d/%02d/%04d",d.getDayOfMonth(),d.getMonthValue(),d.getYear());
    }

    /** Nilai lama yang dianggap usang (nama/alamat contoh seed & ejaan lama)
     *  → dipakai bawaan baru: SARA COFFEE, alamat Kresek. */
    private static final List<String> USANG=List.of(
            "SENJA COFFEE",
            "SARA COFFE",
            "Jl. Kenanga No. 12, Yogyakarta",
            "0812-3456-7890");

    private static String set(String kunci,String def){
        var r=Db.query("SELECT nilai FROM pengaturan WHERE kunci=? AND is_deleted=0",kunci);
        String v=r.isEmpty()?null:Ui.str(r.get(0).get("nilai"));
        if(v==null||v.isBlank()||USANG.contains(v)) v=def;
        return v;
    }
    private static Label rc(String s,String cls){
        Label l=new Label(s);
        for(String c:cls.split(" ")) l.getStyleClass().add(c);
        return l;
    }
    /** Baris header panjang (alamat) — dibungkus agar tidak keluar lebar struk 58 mm. */
    private static Label rcWrap(String s){
        Label l=rc(s,"rc rc-c");
        l.setWrapText(true);
        l.setMaxWidth(276);
        return l;
    }
    private static Label dash(){ return rc("--------------------------------","rc"); }
    private static HBox rrow(String l,String rv){
        return new HBox(8,rc(l,"rc"),Ui.spacer(),rc(rv,"rc"));
    }
}