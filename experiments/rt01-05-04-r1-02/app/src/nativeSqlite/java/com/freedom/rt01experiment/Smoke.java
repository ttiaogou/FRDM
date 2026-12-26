package com.freedom.rt01experiment;
import android.app.Activity;
import android.app.Instrumentation;
import android.database.Cursor;
import android.os.Bundle;
import android.os.Build;
import android.database.sqlite.SQLiteDatabase;
import java.io.File;
import java.nio.file.Files;
import java.security.SecureRandom;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class Smoke extends Instrumentation {
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }
    private static String scalar(SQLiteDatabase db, String sql) {
        try (Cursor c = db.rawQuery(sql, new String[0])) {
            check(c.moveToFirst(), "empty result: " + sql);
            return c.getString(0);
        }
    }
    private static SQLiteDatabase open(File file, byte[] key) {
        return SQLiteDatabase.openOrCreateDatabase(file, null);
    }
    @Override public void onStart() {
        Bundle out = new Bundle();
        StringBuilder evidence = new StringBuilder();
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        try {
            evidence.append("api=").append(Build.VERSION.SDK_INT).append(" abi=").append(Build.SUPPORTED_ABIS[0]).append('\n');
            evidence.append("framework_sqlite=true\n");
            File file = File.createTempFile("rt01-", ".db", getTargetContext().getNoBackupFilesDir());
            try (SQLiteDatabase db = open(file, key)) {
                evidence.append("sqlite_version=").append(scalar(db, "SELECT sqlite_version()")).append('\n');
                
                check(db.enableWriteAheadLogging(), "enable WAL");
                db.execSQL("PRAGMA synchronous=FULL");
                check("wal".equalsIgnoreCase(scalar(db, "PRAGMA journal_mode")), "WAL");
                check("2".equals(scalar(db, "PRAGMA synchronous")), "FULL");
                db.execSQL("CREATE TABLE task(id INTEGER PRIMARY KEY, state TEXT NOT NULL)");
                db.execSQL("CREATE TABLE receipt(id INTEGER PRIMARY KEY, task_id INTEGER NOT NULL)");
                db.beginTransaction();
                try {
                    db.execSQL("INSERT INTO task VALUES(1, 'synthetic-committed')");
                    db.execSQL("INSERT INTO receipt VALUES(1, 1)");
                    db.setTransactionSuccessful();
                } finally { db.endTransaction(); }
                db.beginTransaction();
                try {
                    db.execSQL("INSERT INTO task VALUES(2, 'synthetic-rollback')");
                    db.execSQL("INSERT INTO receipt VALUES(2, 2)");
                    // Deliberately omit setTransactionSuccessful.
                } finally { db.endTransaction(); }
                check("1".equals(scalar(db, "SELECT count(*) FROM task")), "task rollback");
                check("1".equals(scalar(db, "SELECT count(*) FROM receipt")), "receipt rollback");
                evidence.append("wal=PASS synchronous_full=PASS commit=PASS rollback=PASS\n");
            }
            try (SQLiteDatabase db = open(file, key)) {
                check("synthetic-committed".equals(scalar(db, "SELECT state FROM task WHERE id=1")), "reopen state");
                check("1".equals(scalar(db, "SELECT count(*) FROM receipt WHERE task_id=1")), "reopen receipt");
                check("0".equals(scalar(db, "SELECT count(*) FROM task WHERE id=2")), "reopen rollback");
                check("0".equals(scalar(db, "SELECT count(*) FROM receipt WHERE id=2")), "reopen receipt rollback");
            }
            byte[] stored = Files.readAllBytes(file.toPath());
            boolean plain = Arrays.equals(Arrays.copyOf(stored, 16), "SQLite format 3\0".getBytes(StandardCharsets.US_ASCII));
            check(plain == true, "database header");
            evidence.append("reopen=PASS plaintext_header=").append(plain).append(" db_bytes=").append(stored.length).append('\n');
            
            out.putString("stream", evidence + "RT01_SMOKE_OK\n");
            finish(Activity.RESULT_OK, out);
        } catch (Throwable failure) {
            out.putString("stream", evidence + "RT01_SMOKE_FAIL\n" + android.util.Log.getStackTraceString(failure));
            finish(Activity.RESULT_CANCELED, out);
        } finally { Arrays.fill(key, (byte)0); }
    }
}
