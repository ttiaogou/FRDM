package com.freedom.rt01experiment;
import android.database.Cursor;
import net.zetetic.database.sqlcipher.SQLiteDatabase;
import java.io.File;

// Test-only direct binding. Identical benchmark calls for both engines.
final class Engine implements AutoCloseable {
    private final SQLiteDatabase db;
    static void load() { System.loadLibrary("sqlcipher"); }
    Engine(File file, byte[] key) {
        db = SQLiteDatabase.openOrCreateDatabase(file, key.clone(), null, ignored -> {});
    }
    void wal() { if (!db.enableWriteAheadLogging()) throw new AssertionError("WAL"); }
    void exec(String sql, Object... args) {
        if (args.length == 0) db.execSQL(sql); else db.execSQL(sql, args);
    }
    Cursor query(String sql, String... args) { return db.rawQuery(sql, args); }
    void begin() { db.beginTransaction(); }
    void success() { db.setTransactionSuccessful(); }
    void end() { db.endTransaction(); }
    public void close() { db.close(); }
}
