package com.example.domates;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

/**
 * Uygulamanın yerel SQLite veritabanı (Room). Dosya adı: tarim_dss.db
 *
 * Şema değişirse "version" artırılır ve bir Migration eklenir; böylece
 * kullanıcının eski kayıtları güncellemede kaybolmaz.
 */
@Database(entities = {AnalysisRecord.class}, version = 2, exportSchema = false)
public abstract class AppDatabase extends RoomDatabase {

    public abstract AnalysisDao analysisDao();

    /**
     * Sürüm 1 -> 2: hesapla eşitleme için iki sütun eklendi. Eski kayıtlar silinmez;
     * "esitlendi" 0 olarak başlar ve ilk girişte kullanıcının hesabına yüklenirler.
     */
    static final Migration MIGRATION_1_2 = new Migration(1, 2) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE analizler ADD COLUMN bulut_kimligi TEXT");
            db.execSQL("ALTER TABLE analizler ADD COLUMN esitlendi INTEGER NOT NULL DEFAULT 0");
        }
    };

    private static volatile AppDatabase instance;

    /** Bütün uygulama tek bir veritabanı bağlantısını paylaşır. */
    public static AppDatabase get(Context context) {
        if (instance == null) {
            synchronized (AppDatabase.class) {
                if (instance == null) {
                    instance = Room.databaseBuilder(
                            context.getApplicationContext(), AppDatabase.class, "tarim_dss.db"
                    ).addMigrations(MIGRATION_1_2).build();
                }
            }
        }
        return instance;
    }
}
