package com.freedom.rt01experiment;
import android.app.Activity;
import android.app.Instrumentation;
import android.database.Cursor;
import android.os.Bundle;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import java.io.FileOutputStream;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import net.zetetic.database.sqlcipher.SQLiteDatabase;
import java.io.File;
import java.nio.file.Files;
import java.security.SecureRandom;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class Smoke extends Instrumentation {
    private boolean resume;
    @Override public void onCreate(Bundle args) { super.onCreate(args); resume = "resume".equals(args.getString("phase")); start(); }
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
        return SQLiteDatabase.openOrCreateDatabase(file, key.clone(), null, db -> {});
    }
    private static byte[] unwrap(AtomicFile wrapped, String alias, byte[] aad) throws Exception {
        byte[] persisted = wrapped.readFully();
        check(persisted.length == 61 && persisted[0] == 1, "key envelope");
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        SecretKey secret = (SecretKey) store.getKey(alias, null);
        if (secret == null) throw new java.security.InvalidKeyException("missing wrapping key");
        Cipher decrypt = Cipher.getInstance("AES/GCM/NoPadding");
        decrypt.init(Cipher.DECRYPT_MODE, secret, new GCMParameterSpec(128, persisted, 1, 12));
        decrypt.updateAAD(aad);
        return decrypt.doFinal(persisted, 13, 48);
    }
    @Override public void onStart() {
        Bundle out = new Bundle();
        StringBuilder evidence = new StringBuilder();
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        try {
            evidence.append("api=").append(Build.VERSION.SDK_INT).append(" abi=").append(Build.SUPPORTED_ABIS[0]).append('\n');
            System.loadLibrary("sqlcipher"); evidence.append("native_load=PASS\n");
            File file = new File(getTargetContext().getNoBackupFilesDir(), "rt01-key-smoke.db");
            // Isolated synthetic key fixture; no production storage or compatibility path.
            String alias = "rt01.experiment." + file.getName();
            byte[] aad = "rt01/database-key/v1".getBytes(StandardCharsets.UTF_8);
            AtomicFile wrapped = new AtomicFile(new File(file.getPath() + ".key"));
            if (resume) {
                check(file.isFile(), "existing database required");
                byte[] recovered = unwrap(wrapped, alias, aad);
                try (SQLiteDatabase db = SQLiteDatabase.openDatabase(file.getAbsolutePath(), recovered, null,
                        SQLiteDatabase.OPEN_READONLY, ignored -> {}, null)) {
                    check("synthetic-committed".equals(scalar(db, "SELECT state FROM task WHERE id=1")), "restart state");
                    check("1".equals(scalar(db, "SELECT count(*) FROM receipt")), "restart receipt");
                } finally { Arrays.fill(recovered, (byte) 0); }
                byte[] before = Files.readAllBytes(file.toPath());
                byte[] envelope = wrapped.readFully();
                byte[] tampered = envelope.clone();
                tampered[60] ^= 1;
                Files.write(wrapped.getBaseFile().toPath(), tampered);
                boolean rejected = false;
                try { byte[] unexpected = unwrap(wrapped, alias, aad); Arrays.fill(unexpected, (byte) 0); }
                catch (javax.crypto.AEADBadTagException expected) { rejected = true; }
                finally { Files.write(wrapped.getBaseFile().toPath(), envelope); }
                check(rejected, "tampered envelope rejected");
                wrapped.delete();
                rejected = false;
                try { byte[] unexpected = unwrap(wrapped, alias, aad); Arrays.fill(unexpected, (byte) 0); }
                catch (java.io.FileNotFoundException expected) { rejected = true; }
                finally { Files.write(wrapped.getBaseFile().toPath(), envelope); }
                check(rejected, "missing envelope rejected");
                recovered = unwrap(wrapped, alias, aad);
                try (SQLiteDatabase db = SQLiteDatabase.openDatabase(file.getAbsolutePath(), recovered, null,
                        SQLiteDatabase.OPEN_READONLY, ignored -> {}, null)) {
                    check("1".equals(scalar(db, "SELECT count(*) FROM receipt")), "receipt after restored fixture");
                } finally { Arrays.fill(recovered, (byte) 0); }
                KeyStore store = KeyStore.getInstance("AndroidKeyStore");
                store.load(null);
                store.deleteEntry(alias);
                rejected = false;
                try { byte[] unexpected = unwrap(wrapped, alias, aad); Arrays.fill(unexpected, (byte) 0); }
                catch (java.security.InvalidKeyException expected) { rejected = true; }
                check(rejected && !store.containsAlias(alias), "missing alias rejected without regeneration");
                check(Arrays.equals(before, Files.readAllBytes(file.toPath())), "database unchanged after rejection");
                out.putString("stream", evidence + "pid=" + android.os.Process.myPid()
                        + "\nrestart=PASS tamper=PASS missing_envelope=PASS missing_alias=PASS unchanged_file=PASS\nRT01_KEY_RESUME_OK\n");
                finish(Activity.RESULT_OK, out);
                return;
            }
            check(!file.exists() && !wrapped.getBaseFile().exists(), "fresh experiment fixture required");
            KeyGenerator generator = KeyGenerator.getInstance("AES", "AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(alias,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true).build());
            SecretKey wrappingKey = generator.generateKey();
            check(wrappingKey.getEncoded() == null, "wrapping key export");
            Cipher encrypt = Cipher.getInstance("AES/GCM/NoPadding");
            encrypt.init(Cipher.ENCRYPT_MODE, wrappingKey);
            encrypt.updateAAD(aad);
            byte[] iv = encrypt.getIV();
            byte[] ciphertext = encrypt.doFinal(key);
            check(iv.length == 12 && ciphertext.length == 48, "wrapped key size");
            byte[] envelope = new byte[61];
            envelope[0] = 1;
            System.arraycopy(iv, 0, envelope, 1, 12);
            System.arraycopy(ciphertext, 0, envelope, 13, 48);
            FileOutputStream output = wrapped.startWrite();
            try {
                output.write(envelope);
                wrapped.finishWrite(output);
            } catch (Exception failure) {
                wrapped.failWrite(output);
                throw failure;
            }
            byte[] persisted = wrapped.readFully();
            check(Arrays.equals(envelope, persisted), "wrapped key persistence");
            byte[] recovered = unwrap(wrapped, alias, aad);
            try {
                check(Arrays.equals(key, recovered), "wrapped key round trip");
                Arrays.fill(key, (byte) 0);
                System.arraycopy(recovered, 0, key, 0, key.length);
            } finally { Arrays.fill(recovered, (byte) 0); }
            evidence.append("keystore=PASS wrapped_key_roundtrip=PASS wrapped_key_bytes=")
                    .append(persisted.length).append('\n');
            try (SQLiteDatabase db = open(file, key)) {
                evidence.append("sqlite_version=").append(scalar(db, "SELECT sqlite_version()")).append('\n');
                String version = scalar(db, "PRAGMA cipher_version"); check(version != null && !version.isEmpty(), "cipher version"); evidence.append("cipher_version=").append(version).append('\n');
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
            check(plain == false, "database header");
            evidence.append("reopen=PASS plaintext_header=").append(plain).append(" db_bytes=").append(stored.length).append('\n');
            byte[] wrong = key.clone();
            wrong[0] ^= 1;
            boolean rejected = false;
            try (SQLiteDatabase db = SQLiteDatabase.openDatabase(file.getAbsolutePath(), wrong, null, SQLiteDatabase.OPEN_READONLY, ignored -> {}, null)) {
                scalar(db, "SELECT count(*) FROM task");
            } catch (android.database.SQLException expected) {
                rejected = true;
                evidence.append("wrong_key_exception=").append(expected.getClass().getSimpleName()).append('\n');
            }
            check(rejected, "wrong key must fail");
            check(Arrays.equals(stored, Files.readAllBytes(file.toPath())), "wrong key altered database");
            try (SQLiteDatabase db = open(file, key)) {
                check("1".equals(scalar(db, "SELECT count(*) FROM task")), "correct key after wrong key");
            }
            evidence.append("wrong_key=PASS unchanged_file=PASS correct_key_reopen=PASS\n");
            Arrays.fill(wrong, (byte)0);
            out.putString("stream", evidence + "pid=" + android.os.Process.myPid() + "\nRT01_SMOKE_OK\n");
            finish(Activity.RESULT_OK, out);
        } catch (Throwable failure) {
            out.putString("stream", evidence + "RT01_SMOKE_FAIL\n" + android.util.Log.getStackTraceString(failure));
            finish(Activity.RESULT_CANCELED, out);
        } finally { Arrays.fill(key, (byte)0); }
    }
}
