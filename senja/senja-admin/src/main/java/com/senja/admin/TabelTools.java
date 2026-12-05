package com.senja.admin;

import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.TableView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Perkakas tabel untuk semua halaman data:
 * - tabel full-tinggi (ikut tinggi jendela aplikasi, bukan tinggi tetap);
 * - baris halaman « ‹ 1 2 … › » seperti "Menampilkan 1–15 dari 42".
 *
 * Pemakaian di halaman:
 *   refresh: TabelTools.isi(tbl, rows);          // pengganti tbl.setItems(...)
 *   layout : return new VBox(12, toolbar, TabelTools.pasang(tbl));
 * State halaman disimpan di properties tabel — refresh/filter tetap
 * mempertahankan halaman aktif selama masih dalam rentang yang valid.
 */
public final class TabelTools{
    private TabelTools(){}

    /** Baris per halaman. */
    public static final int PER_HALAMAN=15;

    private static final String K_ROWS="tabeltools.rows";
    private static final String K_HAL="tabeltools.hal";
    private static final String K_FOOTER="tabeltools.footer";

    /** Bangun wadah (tabel + baris halaman) yang tumbuh memenuhi tinggi halaman. */
    public static Node pasang(TableView<Map<String,Object>> t){
        HBox footer=new HBox(6);
        footer.setAlignment(Pos.CENTER_LEFT);
        footer.getStyleClass().add("toolbar");
        t.getProperties().put(K_FOOTER,footer);
        VBox.setVgrow(t,Priority.ALWAYS);
        t.setMaxHeight(Double.MAX_VALUE);
        t.setMaxWidth(Double.MAX_VALUE);
        VBox box=new VBox(8,t,footer);
        box.setMaxWidth(Double.MAX_VALUE);
        box.setMaxHeight(Double.MAX_VALUE);
        VBox.setVgrow(box,Priority.ALWAYS);
        footer(t);
        return box;
    }

    /** Set / refresh data. Halaman aktif dipertahankan bila masih valid. */
    public static void isi(TableView<Map<String,Object>> t,List<Map<String,Object>> rows){
        List<Map<String,Object>> data=rows==null?List.of():rows;
        t.getProperties().put(K_ROWS,data);
        int maks=(data.size()+PER_HALAMAN-1)/PER_HALAMAN-1;   // indeks halaman terakhir
        int hal=Math.max(0,Math.min(halaman(t),maks));
        t.getProperties().put(K_HAL,hal);
        int dari=hal*PER_HALAMAN;
        int ke=Math.min(dari+PER_HALAMAN,data.size());
        t.setItems(FXCollections.observableArrayList(data.subList(Math.min(dari,data.size()),ke)));
        if(t.getProperties().containsKey(K_FOOTER)) footer(t);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String,Object>> data(TableView<Map<String,Object>> t){
        return (List<Map<String,Object>>)t.getProperties().getOrDefault(K_ROWS,List.of());
    }

    private static int halaman(TableView<Map<String,Object>> t){
        Object v=t.getProperties().get(K_HAL);
        return v instanceof Integer i?i:0;
    }

    private static void ke(TableView<Map<String,Object>> t,int hal){
        int maks=(data(t).size()+PER_HALAMAN-1)/PER_HALAMAN-1;
        t.getProperties().put(K_HAL,Math.max(0,Math.min(hal,maks)));
        isi(t,data(t));
    }

    /* ---- baris « ‹ 1 2 … › » + info ---- */
    private static void footer(TableView<Map<String,Object>> t){
        HBox f=(HBox)t.getProperties().get(K_FOOTER);
        f.getChildren().clear();
        int n=data(t).size();
        int jmlHal=(n+PER_HALAMAN-1)/PER_HALAMAN;   // jumlah halaman total
        int hal=halaman(t);
        int dari=n==0?0:hal*PER_HALAMAN+1;
        int ke=Math.min((hal+1)*PER_HALAMAN,n);
        f.getChildren().add(Ui.label(
            n==0?"Tidak ada data":"Menampilkan "+dari+"–"+ke+" dari "+n+" data","ph-sub"));
        if(jmlHal<=1) return;   // muat satu halaman → tanpa tombol
        f.getChildren().add(Ui.spacer());
        f.getChildren().add(Ui.btn("«","btn-line btn-sm",()->ke(t,0)));
        f.getChildren().add(Ui.btn("‹","btn-line btn-sm",()->ke(t,hal-1)));
        for(int h:halamanTerlihat(hal,jmlHal))
            f.getChildren().add(h<0?Ui.label("…","mut")
                :Ui.btn(String.valueOf(h+1),h==hal?"btn-acc btn-sm":"btn-line btn-sm",()->ke(t,h)));
        f.getChildren().add(Ui.btn("›","btn-line btn-sm",()->ke(t,hal+1)));
        f.getChildren().add(Ui.btn("»","btn-line btn-sm",()->ke(t,jmlHal-1)));
    }

    /** Daftar nomor halaman untuk tombol; -1 = tanda "…". Contoh: 1 … 4 5 6 … 9. */
    private static List<Integer> halamanTerlihat(int hal,int jmlHal){
        List<Integer> out=new ArrayList<>();
        if(jmlHal<=7){
            for(int h=0;h<jmlHal;h++) out.add(h);
            return out;
        }
        out.add(0);
        if(hal>2) out.add(-1);
        for(int h=Math.max(1,hal-1);h<=Math.min(jmlHal-2,hal+1);h++) out.add(h);
        if(hal<jmlHal-3) out.add(-1);
        out.add(jmlHal-1);
        return out;
    }
}