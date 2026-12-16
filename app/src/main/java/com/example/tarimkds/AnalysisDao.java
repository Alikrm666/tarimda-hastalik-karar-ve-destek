package com.example.tarimkds;

import androidx.annotation.Nullable;
import androidx.room.ColumnInfo;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;

import java.util.List;

@Dao
public interface AnalysisDao {
    @Insert
    long insert(AnalysisRecord record);

    @Insert
    void insertAll(List<AnalysisRecord> records);

    @Query("SELECT * FROM analizler "
            + "WHERE tarih >= :baslangic "
            + "AND (:hastalik IS NULL OR hastalik = :hastalik) "
            + "AND (:yalnizHasta = 0 OR hastalik != 'Saglikli') "
            + "ORDER BY tarih DESC")
    List<AnalysisRecord> filter(long baslangic, @Nullable String hastalik, boolean yalnizHasta);

    @Query("SELECT * FROM analizler WHERE id = :id")
    @Nullable
    AnalysisRecord getById(long id);

    @Query("SELECT hastalik, COUNT(*) AS adet FROM analizler "
            + "WHERE tarih >= :baslangic GROUP BY hastalik ORDER BY adet DESC")
    List<DiseaseCount> countsSince(long baslangic);

    @Query("SELECT COUNT(*) FROM analizler")
    int count();

    @Query("SELECT * FROM analizler WHERE enlem IS NOT NULL AND boylam IS NOT NULL "
            + "ORDER BY tarih DESC LIMIT 1")
    @Nullable
    AnalysisRecord lastWithLocation();

    @Query("UPDATE analizler SET kullanici_notu = :notMetni, esitlendi = 0 WHERE id = :id")
    void updateNote(long id, @Nullable String notMetni);

    @Query("SELECT * FROM analizler WHERE esitlendi = 0 ORDER BY tarih")
    List<AnalysisRecord> unsynced();

    @Query("SELECT COUNT(*) FROM analizler WHERE esitlendi = 0")
    int unsyncedCount();

    @Query("SELECT * FROM analizler WHERE esitlendi = 1")
    List<AnalysisRecord> synced();

    @Query("SELECT * FROM analizler WHERE bulut_kimligi = :kimlik LIMIT 1")
    @Nullable
    AnalysisRecord findByCloudId(String kimlik);

    @Query("UPDATE analizler SET bulut_kimligi = :kimlik WHERE id = :id")
    void setCloudId(long id, String kimlik);

    @Query("UPDATE analizler SET esitlendi = 1 WHERE id = :id "
            + "AND ((kullanici_notu IS NULL AND :gonderilenNot IS NULL) OR kullanici_notu = :gonderilenNot)")
    void markSynced(long id, @Nullable String gonderilenNot);

    @Query("UPDATE analizler SET kullanici_notu = :notMetni WHERE id = :id AND esitlendi = 1")
    void setNoteFromCloud(long id, @Nullable String notMetni);

    @Query("UPDATE analizler SET foto_dosya = :dosya WHERE id = :id")
    void setPhotoFile(long id, @Nullable String dosya);

    @Query("DELETE FROM analizler WHERE id = :id")
    void deleteById(long id);

    @Query("DELETE FROM analizler")
    void deleteAll();

    class DiseaseCount {
        @ColumnInfo(name = "hastalik")
        public String hastalik;

        @ColumnInfo(name = "adet")
        public int adet;
    }
}
