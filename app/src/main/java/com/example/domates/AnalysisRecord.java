package com.example.domates;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * Veritabanındaki "analizler" tablosunun bir satırı: yapılan tek bir yaprak analizi.
 *
 * Room'un kod üreticisi Java sınıflarıyla ek bir Gradle eklentisi gerektirmeden
 * çalıştığı için veritabanı katmanındaki üç dosya (bu sınıf, AnalysisDao, AppDatabase)
 * Java ile yazıldı; uygulamanın geri kalanı Kotlin'dir.
 */
@Entity(
        tableName = "analizler",
        indices = {@Index("tarih"), @Index("hastalik")}
)
public class AnalysisRecord {

    @PrimaryKey(autoGenerate = true)
    public long id;

    /** Analizin yapıldığı an (epoch, milisaniye). */
    public long tarih;

    /** Modelin döndürdüğü sınıf adı, ör. "Gec_Yaniklik". */
    @NonNull
    public String hastalik = "";

    /** Modelin güven skoru, 0-100 arası yüzde. Okunamadıysa null. */
    @ColumnInfo(name = "guven_yuzde")
    @Nullable
    public Double guvenYuzde;

    /** Analiz anındaki hava sıcaklığı (°C). */
    @ColumnInfo(name = "sicaklik_c")
    @Nullable
    public Double sicaklikC;

    /** Analiz anındaki bağıl nem (%). */
    @ColumnInfo(name = "nem_yuzde")
    @Nullable
    public Double nemYuzde;

    /** Sunucunun karar destek önerisi. */
    @NonNull
    public String oneri = "";

    @ColumnInfo(name = "konum_metni")
    @Nullable
    public String konumMetni;

    @Nullable
    public Double enlem;

    @Nullable
    public Double boylam;

    /** Uygulama klasöründeki küçük fotoğrafın dosya adı. */
    @ColumnInfo(name = "foto_dosya")
    @Nullable
    public String fotoDosya;

    /** Kullanıcının bu analize eklediği not (ör. "3. sera, giriş tarafı"). */
    @ColumnInfo(name = "kullanici_notu")
    @Nullable
    public String kullaniciNotu;

    /**
     * Kaydın bütün cihazlarda aynı olan kimliği (UUID). Sunucudaki hesapla eşitlemede
     * kullanılır; yerel "id" her telefonda farklı olabildiği için ayrı tutulur.
     */
    @ColumnInfo(name = "bulut_kimligi")
    @Nullable
    public String bulutKimligi;

    /** Kayıt son haliyle kullanıcının hesabına yüklendiyse true. */
    @ColumnInfo(name = "esitlendi", defaultValue = "0")
    public boolean esitlendi;
}
