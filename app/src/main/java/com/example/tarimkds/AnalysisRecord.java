package com.example.tarimkds;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(
        tableName = "analizler",
        indices = {@Index("tarih"), @Index("hastalik")}
)
public class AnalysisRecord {
    @PrimaryKey(autoGenerate = true)
    public long id;

    public long tarih;

    @NonNull
    public String hastalik = "";

    @ColumnInfo(name = "guven_yuzde")
    @Nullable
    public Double guvenYuzde;

    @ColumnInfo(name = "sicaklik_c")
    @Nullable
    public Double sicaklikC;

    @ColumnInfo(name = "nem_yuzde")
    @Nullable
    public Double nemYuzde;

    @NonNull
    public String oneri = "";

    @ColumnInfo(name = "konum_metni")
    @Nullable
    public String konumMetni;

    @Nullable
    public Double enlem;

    @Nullable
    public Double boylam;

    @ColumnInfo(name = "foto_dosya")
    @Nullable
    public String fotoDosya;

    @ColumnInfo(name = "kullanici_notu")
    @Nullable
    public String kullaniciNotu;

    @ColumnInfo(name = "bulut_kimligi")
    @Nullable
    public String bulutKimligi;

    @ColumnInfo(name = "esitlendi", defaultValue = "0")
    public boolean esitlendi;
}
