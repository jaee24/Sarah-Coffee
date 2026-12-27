package com.senja.admin.page;

import com.senja.admin.*;
import com.senja.core.Const;
import com.senja.core.Db;
import com.senja.core.Uuid;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;

import java.sql.PreparedStatement;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.*;

/**
 * Halaman Shift versi grid mingguan.
 * Kiri: grid pegawai × hari (minggu Senin–Minggu, boleh lintas bulan; pilih
 * minggu lewat dropdown di toolbar di samping tombol "Minggu ini" + geser ‹ ›).
 * Kanan: panel Tambah/Edit Shift — pilih beberapa pegawai, jenis, dan tanggal
 * (klik kalender atau pilih rentang dari–sampai), lalu Tambahkan.
 * Toolbar: editor jam shift di samping kotak cari — jam tersimpan di tabel
 * pengaturan (kunci shift_jam_P / shift_jam_S) dan tersinkron ke aplikasi kasir.
 * Tetap memakai tabel `shift` yang sama (sync ke POS lewat flag dirty).
 */
public class Shift implements Page {
    @Override public String id(){ return "shift"; }
    @Override public String title(){ return "Shift"; }
    @Override public String subtitle(){ return "Jadwal shift mingguan — siapa masuk di hari apa"; }

    private static final String[] DOW={"Sen","Sel","Rab","Kam","Jum","Sab","Min"};
    private static final String[] BLN={"Januari","Februari","Maret","April","Mei","Juni","Juli",
        "Agustus","September","Oktober","November","Desember"};

    private final TextField cari=new TextField();
    private final VBox kiri=new VBox(12);
    private final PanelTambah panel=new PanelTambah();
    /** Dropdown pilih minggu di toolbar — dibuat sekali per view(), disinkronkan render(). */
    private ComboBox<LocalDate> mingguCbRef=null;
    /** Tombol jam shift di toolbar — disimpan agar teksnya bisa diperbarui setelah edit. */
    private Button jamBtnRef=null;

    /** Minggu yang tampil di grid — selalu tanggal Senin, boleh lintas bulan. */
    private LocalDate minggu=senin(LocalDate.now());

    @Override public Node view(){
        cari.getStyleClass().add("inp");
        cari.setPromptText("Cari nama / ID pegawai…");
        cari.setPrefWidth(260);
        cari.textProperty().addListener((o,ov,nv)->render());

        /* Editor jam shift — menempel di samping kotak cari. */
        Button jamBtn=Ui.btn(txtJam(),"btn-line btn-sm",this::formJam);
        jamBtnRef=jamBtn;

        /* Dropdown pilih minggu — daftar minggu yang punya jadwal + minggu berjalan.
         * Dipasang sekali di sini; render() tinggal menyinkronkan isinya. */
        ComboBox<LocalDate> mingguCb=new ComboBox<>();
        mingguCb.getStyleClass().add("inp");
        mingguCb.setPrefWidth(170);
        mingguCb.setButtonCell(mingguCbCell());
        mingguCb.setCellFactory(v->mingguCbCell());
        refreshMingguCombo(mingguCb);
        mingguCb.valueProperty().addListener((o,ov,nv)->{
            if(nv!=null&&!nv.equals(minggu)){ minggu=nv; render(); }
        });
        mingguCbRef=mingguCb;

        HBox toolbar=new HBox(10,cari,jamBtn,Ui.spacer(),
            Ui.btn("Minggu ini","btn-line btn-sm",()->{
                minggu=senin(LocalDate.now());
                render();
            }),mingguCb);

        HBox main=new HBox(12,kiri,panel.node());
        HBox.setHgrow(kiri,Priority.ALWAYS);
        VBox.setVgrow(main,Priority.ALWAYS);

        panel.reset();
        panel.refreshJam();
        render();
        return new VBox(12,toolbar,main);
    }

    /* ================= EDITOR JAM SHIFT ================= */

    /** Jam shift tersimpan di tabel pengaturan dengan kunci shift_jam_P /
     *  shift_jam_S (format "HH:MM-HH:MM", mis. "10:00-16:30"); jatuh kembali
     *  ke bawaan Const.SHIFT_HOURS bila belum pernah diubah / formatnya rusak. */
    static String[] jamShift(String jenis){
        String def=Const.SHIFT_HOURS.get(jenis)[0]+"-"+Const.SHIFT_HOURS.get(jenis)[1];
        String val=AdminApp.pengaturanVal("shift_jam_"+jenis);
        if(val==null||!val.matches("\\d{1,2}:\\d{2}-\\d{1,2}:\\d{2}")) val=def;
        return val.split("-");
    }

    /** Label satu jenis: "10:00–16:30". */
    static String jam(String jenis){ String[] a=jamShift(jenis); return a[0]+"–"+a[1]; }

    /** Teks tombol toolbar: "Jam Shift · P 10:00–16:30 · S 16:30–23:00". */
    private static String txtJam(){
        return "Jam Shift · P "+jam("P")+" · S "+jam("S");
    }

    private static int keMenit(String s){ String[] p=s.split(":"); return Integer.parseInt(p[0])*60+Integer.parseInt(p[1]); }

    /** Dialog edit jam shift — format HH:MM divalidasi, mulai harus sebelum selesai. */
    private void formJam(){
        String[] p=jamShift("P"), s=jamShift("S");
        TextField pm=Ui.tf(p[0]), ps=Ui.tf(p[1]), sm=Ui.tf(s[0]), ss=Ui.tf(s[1]);
        for(TextField t:new TextField[]{pm,ps,sm,ss}) t.setPrefWidth(90);
        Dlg.modal(AdminApp.stage,"Edit Jam Shift",440,dlg->{
            var g=Ui.grid();
            Ui.frow(g,0,"Shift Pagi (P)",new HBox(8,pm,Ui.label("–","mut"),ps));
            Ui.frow(g,1,"Shift Sore (S)",new HBox(8,sm,Ui.label("–","mut"),ss));
            HBox btns=new HBox(10,Ui.spacer(),
                Ui.btn("Batal","btn-line",dlg::close),
                Ui.btn("Simpan","btn-acc",()->{
                    String[] v={pm.getText().trim(),ps.getText().trim(),sm.getText().trim(),ss.getText().trim()};
                    for(String x:v)
                        if(!x.matches("^([01]?\\d|2[0-3]):[0-5]\\d$")){
                            Toast.bad("Format jam harus HH:MM — contoh 10:00"); return; }
                    if(keMenit(v[0])>=keMenit(v[1])){ Toast.bad("Jam mulai pagi harus sebelum jam selesai"); return; }
                    if(keMenit(v[2])>=keMenit(v[3])){ Toast.bad("Jam mulai sore harus sebelum jam selesai"); return; }
                    AdminApp.setPengaturan("shift_jam_P",v[0]+"-"+v[1]);
                    AdminApp.setPengaturan("shift_jam_S",v[2]+"-"+v[3]);
                    Toast.ok("Jam shift tersimpan — tersinkron otomatis ke aplikasi kasir");
                    if(jamBtnRef!=null) jamBtnRef.setText(txtJam());
                    panel.refreshJam();
                    dlg.close();
                }));
            btns.setAlignment(Pos.CENTER_RIGHT);
            return new VBox(10,g,
                Ui.label("Contoh 10:00 dan 16:30. Jam ini dipakai aplikasi kasir untuk membuka "
                    +"absen masuk (30 menit sebelum mulai) dan absen pulang (setelah selesai).","mut"),
                btns);
        });
    }

    /* ================= GRID MINGGUAN ================= */

    private void render(){
        LocalDate awal=minggu;                 // Senin
        LocalDate akhir=minggu.plusDays(6);    // Minggu — boleh beda bulan
        List<String> hari=new ArrayList<>();
        for(LocalDate d=awal;!d.isAfter(akhir);d=d.plusDays(1)) hari.add(d.toString());
        syncMingguCombo();

        // pegawai: kasir aktif, difilter kotak pencarian
        String q="%"+cari.getText().toLowerCase()+"%";
        List<Map<String,Object>> pegawai=Db.query("""
            SELECT id,kode,nama,level FROM users
            WHERE is_deleted=0 AND level='kasir' AND (lower(nama) LIKE ? OR lower(kode) LIKE ?)
            ORDER BY kode""",q,q);
        long aktif=Ui.lng(Db.query(
            "SELECT COUNT(*) n FROM users WHERE is_deleted=0 AND level='kasir'").get(0).get("n"));

        // jadwal pada rentang minggu ini → peta "user_id|tanggal" → jenis
        Map<String,String> jadwal=new HashMap<>();
        Db.query("SELECT user_id,tanggal,jenis FROM shift WHERE is_deleted=0 AND tanggal>=? AND tanggal<=?",
                awal.toString(),akhir.toString())
          .forEach(r->jadwal.put(Ui.str(r.get("user_id"))+"|"+Ui.str(r.get("tanggal")),Ui.str(r.get("jenis"))));

        List<Map<String,Object>> rows=new ArrayList<>();
        for(var u:pegawai){
            Map<String,Object> r=new HashMap<>();
            r.put("id",u.get("id")); r.put("kode",u.get("kode"));
            r.put("nama",u.get("nama")); r.put("level",u.get("level"));
            for(int i=0;i<hari.size();i++)
                r.put("d"+i,jadwal.get(Ui.str(u.get("id"))+"|"+hari.get(i)));
            rows.add(r);
        }

        TableView<Map<String,Object>> t=Ui.table();
        t.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);   // lebar kolom tetap → bisa scroll kiri-kanan
        TableColumn<Map<String,Object>,String> nama=kolNama();
        t.getColumns().add(nama);
        for(int i=0;i<hari.size();i++) t.getColumns().add(kolHari(hari.get(i),i));
        t.getColumns().add(Ui.actCol(r->panel.mulaiEdit(Ui.str(r.get("id")),hari,jadwal),null));
        t.setItems(FXCollections.observableArrayList(rows));
        t.setMaxWidth(Double.MAX_VALUE);
        t.setMaxHeight(Double.MAX_VALUE);
        VBox.setVgrow(t,Priority.ALWAYS);   // tabel memenuhi tinggi aplikasi
        // kolom nama menyerap sisa lebar supaya tidak ada celah kosong di kanan;
        // kalau tempat kurang, lebar nama mentok 190 → scroll horizontal aktif
        t.widthProperty().addListener((o,ov,w)->nama.setPrefWidth(
            Math.max(190,w.doubleValue()-hari.size()*76-94)));

        HBox kepala=new HBox(10,
            new VBox(2,Ui.label(fmtRentang(awal,akhir),"h3"),
                Ui.label("Jadwal mingguan · "+aktif+" pegawai aktif · "+jadwal.size()+" shift","ph-sub")),
            Ui.spacer(),legenda(),
            Ui.btn("‹","btn-line btn-sm",()->geser(-1)),
            Ui.btn("›","btn-line btn-sm",()->geser(1)));

        VBox banner=new VBox(2,
            Ui.label("Atur beberapa pegawai sekaligus","fr"),
            Ui.label("Pilih pegawai, jenis shift, dan tanggal pada panel Tambah Shift. "
                +"Tombol Edit pada baris pegawai membuka jadwalnya minggu ini. "
                +"Semua perubahan tersinkron otomatis ke aplikasi kasir.","ph-sub"));
        banner.setStyle("-fx-background-color:-bg;-fx-background-radius:10;-fx-padding:10 14;");

        VBox card=Ui.card(kepala,t,banner);
        card.setSpacing(10);
        card.setMaxWidth(Double.MAX_VALUE);
        card.setMaxHeight(Double.MAX_VALUE);
        VBox.setVgrow(card,Priority.ALWAYS);
        kiri.getChildren().setAll(card);
    }

    private void geser(int arah){
        minggu=minggu.plusWeeks(arah);
        render();
    }

    /* ---- dropdown pilih minggu (toolbar, di samping tombol "Minggu ini") ---- */

    /** Sinkronkan isi dropdown dengan data terbaru: minggu berjalan + semua
     *  minggu yang punya jadwal, lalu pilih kembali minggu yang tampil di grid.
     *  Dipanggil dari render(); aman dari listener-loop karena setValue ke nilai
     *  yang sama tidak memicu listener (dan listener memfilter !nv.equals(minggu)). */
    private void syncMingguCombo(){
        ComboBox<LocalDate> cb=mingguCbRef;
        if(cb==null) return;
        TreeSet<LocalDate> daftar=new TreeSet<>();
        daftar.add(senin(LocalDate.now()));                      // minggu berjalan selalu tersedia
        Db.query("SELECT DISTINCT tanggal FROM shift WHERE is_deleted=0")
          .forEach(m->daftar.add(senin(LocalDate.parse(Ui.str(m.get("tanggal"))))));
        cb.getItems().setAll(daftar);
        if(!daftar.contains(minggu)){                             // minggu digeser ‹ › tanpa jadwal
            daftar.add(minggu);
            cb.getItems().setAll(daftar);
        }
        cb.setValue(minggu);
    }

    /** Isi awal dropdown saat view() dibuat. */
    private void refreshMingguCombo(ComboBox<LocalDate> cb){
        mingguCbRef=cb;
        syncMingguCombo();
    }

    /** Sel combo: label "5–11 Okt" + tanda minggu berjalan "(ini)". */
    private static ListCell<LocalDate> mingguCbCell(){
        return new ListCell<>(){
            @Override protected void updateItem(LocalDate d,boolean empty){
                super.updateItem(d,empty);
                if(empty||d==null){ setText(null); setGraphic(null); return; }
                String t=fmtChipStatic(d);
                if(d.equals(senin(LocalDate.now()))) t+="  (ini)";
                setText(t);
            }
        };
    }

    /** Label combo "5–11 Okt" / "29 Okt – 4 Nov" (+ tahun kalau beda dari tahun ini). */
    private static String fmtChipStatic(LocalDate m){
        LocalDate s=m.plusDays(6);
        String t=m.getMonth()==s.getMonth()
            ?m.getDayOfMonth()+"–"+s.getDayOfMonth()+" "+Ui.MB[m.getMonthValue()-1]
            :m.getDayOfMonth()+" "+Ui.MB[m.getMonthValue()-1]+" – "+s.getDayOfMonth()+" "+Ui.MB[s.getMonthValue()-1];
        int y=LocalDate.now().getYear();
        if(m.getYear()!=y||s.getYear()!=y) t+=" "+s.getYear();
        return t;
    }

    /** Senin dari tanggal d (minggu = Senin–Minggu). */
    private static LocalDate senin(LocalDate d){
        return d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    /** Judul minggu: "29 Okt – 4 Nov 2026" (boleh lintas bulan). */
    private String fmtRentang(LocalDate a,LocalDate b){
        return a.getDayOfMonth()+" "+Ui.MB[a.getMonthValue()-1]+" – "
            +b.getDayOfMonth()+" "+Ui.MB[b.getMonthValue()-1]+" "+b.getYear();
    }

    private HBox legenda(){
        Label n=Ui.label("—  tidak dijadwalkan","mut");
        n.setStyle("-fx-font-size:11px;");
        HBox h=new HBox(8,Ui.label("P · Pagi","bdg bdg-w"),Ui.label("S · Sore","bdg bdg-d"),n);
        h.setAlignment(Pos.CENTER_LEFT);
        return h;
    }

    /** Kolom nama: nama bold + "kode · level" di bawahnya (2 baris, seperti kartu pegawai). */
    private TableColumn<Map<String,Object>,String> kolNama(){
        TableColumn<Map<String,Object>,String> c=new TableColumn<>("Pegawai");
        c.setPrefWidth(190); c.setMinWidth(150);
        c.setCellValueFactory(cv->new SimpleStringProperty(Ui.str(cv.getValue().get("nama"))));
        c.setCellFactory(col->new TableCell<>(){
            @Override protected void updateItem(String v,boolean e){
                super.updateItem(v,e);
                if(e||v==null||getTableRow()==null||getTableRow().getItem()==null){ setGraphic(null); return; }
                Map<String,Object> r=getTableRow().getItem();
                String lvl=Ui.str(r.get("level"));
                if(!lvl.isEmpty()) lvl=Character.toUpperCase(lvl.charAt(0))+lvl.substring(1);
                setGraphic(new VBox(1,Ui.label(v,"fr"),Ui.label(Ui.str(r.get("kode"))+" · "+lvl,"ph-sub")));
            }
        });
        return c;
    }

    /** Kolom satu hari: chip P (bdg-w) / S (bdg-d) / "—" kalau kosong. */
    private TableColumn<Map<String,Object>,String> kolHari(String iso,int idx){
        LocalDate d=LocalDate.parse(iso);
        TableColumn<Map<String,Object>,String> c=new TableColumn<>(
            DOW[d.getDayOfWeek().getValue()-1]+" "+d.getDayOfMonth()+" "+Ui.MB[d.getMonthValue()-1]);
        c.setPrefWidth(72); c.setMinWidth(60);
        c.setCellFactory(col->new TableCell<>(){
            @Override protected void updateItem(String v,boolean e){
                super.updateItem(v,e);
                setAlignment(Pos.CENTER);
                if(e||v==null||v.isEmpty()){
                    Label kos=Ui.label("—","mut");
                    kos.setStyle("-fx-font-size:11px;");
                    setGraphic(kos);
                    return;
                }
                Label l=new Label(v);
                l.getStyleClass().addAll("bdg","P".equals(v)?"bdg-w":"bdg-d");
                setGraphic(l);
            }
        });
        c.setCellValueFactory(cv->new SimpleStringProperty(Ui.str(cv.getValue().get("d"+idx))));
        return c;
    }

    /* ================= PANEL TAMBAH / EDIT SHIFT (kanan) ================= */

    private final class PanelTambah{
        final List<String> terpilih=new ArrayList<>();     // user_id terpilih
        final TreeSet<String> dipilih=new TreeSet<>();     // tanggal ISO terpilih
        String jenis="P";
        LocalDate kalBulan=LocalDate.now().withDayOfMonth(1);
        String editId=null, editNama=null;
        List<String> editHari=List.of();

        final Label judul=Ui.label("Tambah shift","h3");
        final Label sub=Ui.label("Susun jadwal untuk satu atau lebih pegawai.","ph-sub");
        final TextField cariField=new TextField();
        final VBox hasil=new VBox(4);
        final VBox terpilihBox=new VBox(4);
        final Label nPeg=Ui.label("","bdg bdg-a");
        final Label lblP1=Ui.label("P · Pagi","fr"), lblP2=Ui.label(jam("P"),"ph-sub");
        final Label lblS1=Ui.label("S · Sore","fr"), lblS2=Ui.label(jam("S"),"ph-sub");
        final VBox kartuP=new VBox(lblP1,lblP2);
        final VBox kartuS=new VBox(lblS1,lblS2);
        final Label lblBulanKal=Ui.label("","fr");
        final GridPane kal=new GridPane();
        final Label lblTanggal=Ui.label("","mut");
        final VBox ringkasan=new VBox(2);
        final Button btnAksi=Ui.btn("Tambahkan","btn-acc",this::simpan);
        final DatePicker rDari=new DatePicker(), rSampai=new DatePicker();

        Node node(){
            cariField.getStyleClass().add("inp");
            cariField.setPromptText("Cari berdasarkan ID / nama…");
            cariField.textProperty().addListener((o,ov,nv)->refreshHasil());
            rDari.getStyleClass().add("inp");   rDari.setPrefWidth(112);   rDari.setPromptText("Dari");
            rSampai.getStyleClass().add("inp"); rSampai.setPrefWidth(112); rSampai.setPromptText("Sampai");
            lblBulanKal.setStyle("-fx-font-weight:bold;");

            HBox jenisRow=new HBox(8,kartuP,kartuS);
            HBox.setHgrow(kartuP,Priority.ALWAYS);
            HBox.setHgrow(kartuS,Priority.ALWAYS);
            kartuP.setOnMouseClicked(e->{ jenis="P"; refreshJenis(); });
            kartuS.setOnMouseClicked(e->{ jenis="S"; refreshJenis(); });

            HBox barBulan=new HBox(10,
                Ui.btn("‹","btn-line btn-sm",()->gantiBulan(-1)),
                Ui.spacer(),lblBulanKal,Ui.spacer(),
                Ui.btn("›","btn-line btn-sm",()->gantiBulan(1)));
            barBulan.setAlignment(Pos.CENTER_LEFT);

            Button batal=Ui.btn("Batal","btn-line",this::reset);
            HBox tombol=new HBox(8,batal,btnAksi);
            HBox.setHgrow(batal,Priority.ALWAYS);
            HBox.setHgrow(btnAksi,Priority.ALWAYS);
            btnAksi.setMaxWidth(Double.MAX_VALUE);

            VBox card=Ui.card(
                new HBox(10,judul,Ui.spacer(),Ui.btn("×","btn-line btn-sm",this::reset)),
                sub,
                Ui.label("Pilih pegawai","flbl"),
                cariField,hasil,
                new HBox(10,Ui.label("Pegawai terpilih","flbl"),Ui.spacer(),nPeg),
                terpilihBox,
                Ui.label("Jenis shift","flbl"),
                jenisRow,
                Ui.label("Pilih rentang tanggal (dari – sampai)","flbl"),
                new HBox(8,rDari,rSampai,Ui.btn("Pilih","btn-line btn-sm",this::pilihRentang)),
                Ui.label("…atau klik tanggal pada kalender","ph-sub"),
                barBulan,kalHeader(),kal,lblTanggal,ringkasan,tombol);
            card.setPrefWidth(300);
            card.setMinWidth(290);

            ScrollPane sp=new ScrollPane(card);
            sp.getStyleClass().add("scr");
            sp.setFitToWidth(true);
            sp.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
            sp.setPrefWidth(326);
            sp.setMinWidth(326);
            sp.setMaxHeight(Double.MAX_VALUE);   // panel ikut tinggi aplikasi, scroll sendiri
            return sp;
        }

        private GridPane kalHeader(){
            GridPane g=new GridPane();
            for(int i=0;i<7;i++){
                ColumnConstraints cc=new ColumnConstraints();
                cc.setPercentWidth(100.0/7);
                g.getColumnConstraints().add(cc);
                Label l=Ui.label(DOW[i],"cell-l");
                l.setStyle("-fx-font-size:10px;-fx-font-weight:bold;");
                l.setMaxWidth(Double.MAX_VALUE);
                l.setAlignment(Pos.CENTER);
                g.add(l,i,0);
            }
            return g;
        }

        void reset(){
            editId=null; editNama=null; editHari=List.of();
            terpilih.clear(); dipilih.clear(); jenis="P";
            kalBulan=LocalDate.now().withDayOfMonth(1);
            cariField.clear();
            judul.setText("Tambah shift");
            sub.setText("Susun jadwal untuk satu atau lebih pegawai.");
            btnAksi.setText("Tambahkan");
            refreshHasil(); refreshTerpilih(); refreshJenis(); refreshPilihan();
        }

        /** Segarkan label jam pada kartu P / S sesuai pengaturan terbaru. */
        void refreshJam(){
            lblP2.setText(jam("P"));
            lblS2.setText(jam("S"));
        }

        void mulaiEdit(String uid,List<String> hariGrid,Map<String,String> jadwal){
            editId=uid;
            editHari=List.copyOf(hariGrid);
            var u=Db.query("SELECT kode,nama FROM users WHERE id=?",uid);
            editNama=u.isEmpty()?"pegawai":Ui.str(u.get(0).get("nama"));
            terpilih.clear(); terpilih.add(uid);
            dipilih.clear();
            int p=0,s=0;
            for(String d:hariGrid){
                String j=jadwal.get(uid+"|"+d);
                if(j==null) continue;
                dipilih.add(d);
                if("P".equals(j)) p++; else s++;
            }
            jenis=p>=s?"P":"S";
            if(!hariGrid.isEmpty()) kalBulan=LocalDate.parse(hariGrid.get(0)).withDayOfMonth(1);
            judul.setText("Edit shift");
            sub.setText("Edit jadwal "+editNama+" — minggu yang tampil di grid. "
                +"Tanggal yang tidak dicentang akan dihapus.");
            btnAksi.setText("Simpan Perubahan");
            refreshHasil(); refreshTerpilih(); refreshJenis(); refreshPilihan();
        }

        private void gantiBulan(int arah){
            kalBulan=kalBulan.plusMonths(arah);
            refreshPilihan();
        }

        private void pilihRentang(){
            LocalDate a=rDari.getValue(),b=rSampai.getValue();
            if(a==null||b==null){ Toast.bad("Pilih tanggal dari & sampai dulu"); return; }
            if(b.isBefore(a)){ Toast.bad("Tanggal sampai tidak boleh sebelum dari"); return; }
            for(LocalDate d=a;!d.isAfter(b);d=d.plusDays(1)) dipilih.add(d.toString());
            refreshPilihan();
        }

        /* ---- hasil pencarian pegawai ---- */
        private void refreshHasil(){
            hasil.getChildren().clear();
            String q="%"+cariField.getText().toLowerCase()+"%";
            List<Map<String,Object>> daftar=Db.query("""
                SELECT id,kode,nama FROM users
                WHERE is_deleted=0 AND level='kasir' AND (lower(nama) LIKE ? OR lower(kode) LIKE ?)
                ORDER BY kode""",q,q);
            int n=0;
            for(var u:daftar){
                String uid=Ui.str(u.get("id"));
                if(terpilih.contains(uid)) continue;
                if(n>=5){
                    hasil.getChildren().add(Ui.label("… lainnya disembunyikan, perketik pencarian.","mut"));
                    break;
                }
                hasil.getChildren().add(barisPegawai(u,false));
                n++;
            }
            if(hasil.getChildren().isEmpty())
                hasil.getChildren().add(Ui.label("Pegawai tidak ditemukan / sudah dipilih.","mut"));
        }

        private HBox barisPegawai(Map<String,Object> u,boolean sudah){
            Label av=new Label(inisial(Ui.str(u.get("nama"))));
            av.getStyleClass().addAll("avatar","avatar-sm");
            HBox b=new HBox(8,av,
                new VBox(1,Ui.label(Ui.str(u.get("nama")),"fr"),Ui.label(Ui.str(u.get("kode")),"ph-sub")),
                Ui.spacer());
            b.setAlignment(Pos.CENTER_LEFT);
            if(sudah)
                b.getChildren().add(Ui.btn("×","btn-line btn-sm",()->{
                    terpilih.remove(Ui.str(u.get("id")));
                    refreshTerpilih(); refreshHasil();
                }));
            else
                b.getChildren().add(Ui.btn("Pilih","btn-line btn-sm",()->{
                    terpilih.add(Ui.str(u.get("id")));
                    refreshHasil(); refreshTerpilih();
                }));
            return b;
        }

        private String inisial(String nama){
            String[] p=nama.trim().split("\\s+");
            return (p.length>=2?p[0].substring(0,1)+p[1].substring(0,1)
                :nama.substring(0,Math.min(2,nama.length()))).toUpperCase();
        }

        /* ---- pegawai terpilih ---- */
        private void refreshTerpilih(){
            terpilihBox.getChildren().clear();
            for(String uid:terpilih){
                var u=Db.query("SELECT id,kode,nama FROM users WHERE id=?",uid);
                if(!u.isEmpty()) terpilihBox.getChildren().add(barisPegawai(u.get(0),true));
            }
            if(terpilihBox.getChildren().isEmpty())
                terpilihBox.getChildren().add(Ui.label("Belum ada pegawai dipilih.","mut"));
            nPeg.setText(terpilih.size()+" pegawai");
            refreshRingkasan();
        }

        /* ---- jenis shift ---- */
        private void refreshJenis(){
            stylJenis(kartuP,"P".equals(jenis),lblP1);
            stylJenis(kartuS,"S".equals(jenis),lblS1);
            refreshRingkasan();
        }

        private void stylJenis(VBox k,boolean on,Label jud){
            k.setStyle((on
                ?"-fx-background-color:-acc-soft;-fx-border-color:-acc;"
                :"-fx-background-color:transparent;-fx-border-color:-line2;")
                +"-fx-border-width:1.5;-fx-border-radius:10;-fx-background-radius:10;"
                +"-fx-padding:8 12;-fx-spacing:1;-fx-cursor:hand;-fx-max-width:Infinity;");
            jud.setStyle(on?"-fx-text-fill:-acc;-fx-font-weight:bold;":"-fx-text-fill:-ink;");
        }

        /* ---- kalender ---- */
        private void refreshPilihan(){
            refreshKal();
            if(dipilih.isEmpty()){
                lblTanggal.setText("Klik tanggal pada kalender untuk memilih.");
                lblTanggal.setStyle("-fx-font-size:12px;");
            }else{
                lblTanggal.setText(fmtListTanggal()+" · "+dipilih.size()+" tanggal dipilih");
                lblTanggal.setStyle("-fx-font-size:12px;-fx-text-fill:-acc;-fx-font-weight:bold;");
            }
            refreshRingkasan();
        }

        private void refreshKal(){
            kal.getChildren().clear();
            kal.getColumnConstraints().clear();
            for(int i=0;i<7;i++){
                ColumnConstraints cc=new ColumnConstraints();
                cc.setPercentWidth(100.0/7);
                kal.getColumnConstraints().add(cc);
            }
            lblBulanKal.setText(BLN[kalBulan.getMonthValue()-1]+" "+kalBulan.getYear());
            int offset=kalBulan.getDayOfWeek().getValue()-1;   // Senin → kolom 0
            int hariKe=1,baris=1;
            while(hariKe<=kalBulan.lengthOfMonth()){
                for(int kol=0;kol<7&&hariKe<=kalBulan.lengthOfMonth();kol++){
                    if(baris==1&&kol<offset) continue;
                    kal.add(dayCell(kalBulan.withDayOfMonth(hariKe)),kol,baris);
                    hariKe++;
                }
                baris++;
            }
        }

        private Label dayCell(LocalDate d){
            String iso=d.toString();
            Label l=new Label(String.valueOf(d.getDayOfMonth()));
            boolean on=dipilih.contains(iso);
            boolean today=d.equals(LocalDate.now());
            String st="-fx-alignment:center;-fx-pref-height:26;-fx-max-width:Infinity;"
                +"-fx-background-radius:8;-fx-cursor:hand;-fx-font-size:12px;";
            if(on) st+="-fx-background-color:-acc;-fx-text-fill:-acc-c;-fx-font-weight:bold;";
            else{
                st+="-fx-text-fill:-ink2;";
                if(today)
                    st+="-fx-border-color:-acc;-fx-border-radius:8;-fx-border-width:1;"
                        +"-fx-font-weight:bold;";
            }
            l.setStyle(st);
            l.setOnMouseClicked(e->{
                if(dipilih.contains(iso)) dipilih.remove(iso);
                else dipilih.add(iso);
                refreshPilihan();
            });
            return l;
        }

        private String fmtListTanggal(){
            List<String> out=new ArrayList<>();
            int n=0;
            for(String iso:dipilih){
                if(n>=10){ out.add("…"); break; }
                LocalDate d=LocalDate.parse(iso);
                out.add(d.getDayOfMonth()+" "+Ui.MB[d.getMonthValue()-1]);
                n++;
            }
            return String.join(", ",out);
        }

        /* ---- ringkasan penugasan ---- */
        private void refreshRingkasan(){
            ringkasan.getChildren().clear();
            ringkasan.setStyle("-fx-background-color:-ok-soft;-fx-background-radius:10;"
                +"-fx-border-color:-ok;-fx-border-width:0 0 0 3;-fx-padding:10 12;-fx-spacing:1;");
            if(terpilih.isEmpty()||dipilih.isEmpty()){
                ringkasan.getChildren().add(
                    Ui.label("Ringkasan penugasan tampil setelah pegawai & tanggal dipilih.","ph-sub"));
                return;
            }
            Set<String> ada=new HashSet<>();
            for(var r:Db.query("SELECT user_id,tanggal FROM shift WHERE is_deleted=0 AND tanggal>=? AND tanggal<=?",
                    dipilih.first(),dipilih.last())){
                if(terpilih.contains(Ui.str(r.get("user_id")))
                        &&dipilih.contains(Ui.str(r.get("tanggal"))))
                    ada.add(Ui.str(r.get("user_id"))+"|"+Ui.str(r.get("tanggal")));
            }
            int total=terpilih.size()*dipilih.size(), ganti=ada.size(), baru=total-ganti;
            ringkasan.getChildren().add(Ui.label(baru+" penugasan baru","fr"));
            ringkasan.getChildren().add(Ui.label(terpilih.size()+" pegawai × "+dipilih.size()+" tanggal · Shift "
                +("P".equals(jenis)?"Pagi":"Sore")+".","ph-sub"));
            if(ganti>0){
                Label w=Ui.label(ganti+" jadwal lama akan diperbarui.","ph-sub");
                w.setStyle("-fx-text-fill:-warn;");
                ringkasan.getChildren().add(w);
            }
        }

        /* ---- simpan ---- */
        private void simpan(){
            if(terpilih.isEmpty()){ Toast.bad("Pilih minimal satu pegawai"); return; }
            if(dipilih.isEmpty()){ Toast.bad("Pilih tanggal pada kalender / rentang"); return; }
            long now=System.currentTimeMillis();
            int[] n={0};
            Db.tx(c->{
                try(PreparedStatement cari=c.prepareStatement("SELECT id FROM shift WHERE user_id=? AND tanggal=?");
                    PreparedStatement up=c.prepareStatement(
                        "UPDATE shift SET jenis=?,is_deleted=0,updated_at=?,dirty=1 WHERE id=?");
                    PreparedStatement ins=c.prepareStatement(
                        "INSERT INTO shift(id,user_id,tanggal,jenis,created_at,updated_at,is_deleted,dirty) VALUES(?,?,?,?,?,?,0,1)")){
                    for(String uid:terpilih) for(String d:dipilih){
                        cari.setString(1,uid); cari.setString(2,d);
                        String id=null;
                        try(var rs=cari.executeQuery()){ if(rs.next()) id=rs.getString(1); }
                        if(id!=null){
                            up.setString(1,jenis); up.setLong(2,now); up.setString(3,id);
                            up.executeUpdate();
                        }else{
                            ins.setString(1,Uuid.rand()); ins.setString(2,uid); ins.setString(3,d);
                            ins.setString(4,jenis); ins.setLong(5,now); ins.setLong(6,now);
                            ins.executeUpdate();
                        }
                        n[0]++;
                    }
                }
                if(editId!=null){
                    try(PreparedStatement del=c.prepareStatement(
                        "UPDATE shift SET is_deleted=1,updated_at=?,dirty=1 WHERE is_deleted=0 AND user_id=? AND tanggal=?")){
                        for(String d:editHari){
                            if(dipilih.contains(d)) continue;
                            del.setLong(1,now); del.setString(2,editId); del.setString(3,d);
                            del.addBatch();
                        }
                        del.executeBatch();
                    }
                }
            });
            Toast.ok(editId!=null?"Jadwal "+editNama+" diperbarui":n[0]+" penugasan shift tersimpan");
            reset();
            render();
        }
    }
}