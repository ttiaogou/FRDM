package com.freedom.rt01experiment;
import android.app.Activity;
import android.app.Instrumentation;
import android.database.Cursor;
import android.os.Bundle;
import android.os.Build;
import android.os.Debug;
import android.os.SystemClock;
import java.io.File;
import java.io.PrintWriter;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Random;

public final class Benchmark extends Instrumentation {
    private static final int[] CAPACITIES = {0,500,1000,2000,5000,10000};
    private static final String[] OPS = {"insert","read30","task_message","unknown","receipt_ledger","cleanup","mixed"};
    private static final int WARMUP=20, SAMPLES=200, SUSTAINED=1000;
    private final String[] bodies = new String[100];
    private int repeat;
    private PrintWriter samples, metrics;
    private int cycles;
    private final StringBuilder configuration = new StringBuilder();
    private static long now() { return SystemClock.elapsedRealtimeNanos(); }
    private static void check(boolean b,String label) { if(!b) throw new AssertionError(label); }
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        repeat=Integer.parseInt(args.getString("repeat","1"));
        start();
    }
    private static String scalar(Engine db,String sql,String... args) {
        try(Cursor c=db.query(sql,args)) { check(c.moveToFirst(),sql); return c.getString(0); }
    }
    private static long number(Engine db,String sql,String... args) { return Long.parseLong(scalar(db,sql,args)); }
    private static void tx(Engine db,Runnable work) {
        db.begin(); try { work.run(); db.success(); } finally { db.end(); }
    }
    private void raw(int cap,String phase,int i,String op,long ns) {
        samples.printf(java.util.Locale.ROOT,"%d,%d,%s,%d,%s,%d%n",repeat,cap,phase,i,op,ns);
    }
    private void flush() {
        samples.flush(); metrics.flush();
        check(!samples.checkError()&&!metrics.checkError(),"evidence write failed");
    }
    private void snapshot(Engine db,File file,int cap,String phase,String point,long elapsed) {
        long rows=number(db,"SELECT count(*) FROM message");
        Runtime r=Runtime.getRuntime();
        File wal=new File(file.getPath()+"-wal");
        metrics.printf(java.util.Locale.ROOT,"%d,%d,%s,%s,%d,%d,%d,%d,%d,%d,%d%n",repeat,cap,phase,point,rows,file.length(),wal.length(),r.totalMemory()-r.freeMemory(),Debug.getNativeHeapAllocatedSize(),Debug.getPss(),elapsed);
    }
    private void configure(Engine db,int cap) {
        db.wal();
        db.exec("PRAGMA synchronous=FULL");
        db.exec("PRAGMA foreign_keys=ON");
        db.begin();
        try {
            check("wal".equalsIgnoreCase(scalar(db,"PRAGMA journal_mode")),"journal_mode");
            check(number(db,"PRAGMA synchronous")==2,"writer synchronous");
            check(number(db,"PRAGMA page_size")==4096,"db page_size");
            long before=number(db,"PRAGMA wal_autocheckpoint");
            long assigned=number(db,"PRAGMA wal_autocheckpoint=1000");
            long effective=number(db,"PRAGMA wal_autocheckpoint");
            configuration.append("capacity=").append(cap).append(" checkpoint_before=").append(before).append(" checkpoint_assigned=").append(assigned).append(" checkpoint_effective=").append(effective).append('\n');
            check(assigned==1000&&effective==1000,"writer wal_autocheckpoint="+effective);
            check(number(db,"PRAGMA foreign_keys")==1,"foreign_keys");
            db.success();
        } finally {db.end();}
    }
    private void schema(Engine db) {
        db.exec("CREATE TABLE message(id INTEGER PRIMARY KEY, contact INTEGER NOT NULL, body TEXT NOT NULL)");
        db.exec("CREATE INDEX message_contact_id ON message(contact,id DESC)");
        db.exec("CREATE TABLE task(id INTEGER PRIMARY KEY, message_id INTEGER NOT NULL REFERENCES message(id), state TEXT NOT NULL)");
        db.exec("CREATE TABLE receipt(id INTEGER PRIMARY KEY REFERENCES task(id))");
        db.exec("CREATE TABLE ledger(id INTEGER PRIMARY KEY, sent INTEGER NOT NULL)");
        db.exec("INSERT INTO ledger VALUES(1,0)");
    }
    private void insert(Engine db,long id,int contact) {
        db.exec("INSERT INTO message VALUES(?,?,?)",id,contact,bodies[(int)(id%bodies.length)]);
    }
    private void cycle(Engine db,int cap,String phase,int i,boolean record) {
        long id=cap+2L*cycles+1, tid=cycles+1;
        int contact=cycles%20;
        long[] times=new long[7];
        long t=now();
        tx(db,()->insert(db,id,contact));
        times[0]=now()-t;
        t=now();
        int count=0; long previous=Long.MAX_VALUE;
        try(Cursor c=db.query("SELECT id,body FROM message WHERE contact=? ORDER BY id DESC LIMIT 30",Integer.toString(contact))) {
            while(c.moveToNext()) {
                long value=c.getLong(0);
                check(value<previous && c.getString(1).length()==512,"read ordering/payload");
                previous=value; count++;
            }
        }
        check(count>0&&count<=30,"read cardinality");
        times[1]=now()-t;
        t=now();
        tx(db,()->{
            insert(db,id+1,contact);
            db.exec("INSERT INTO task VALUES(?,?,'READY')",tid,id+1);
        });
        times[2]=now()-t;
        t=now();
        tx(db,()->db.exec("UPDATE task SET state='UNKNOWN' WHERE id=? AND state='READY'",tid));
        times[3]=now()-t;
        t=now();
        tx(db,()->{
            db.exec("UPDATE task SET state='SENT' WHERE id=? AND state='UNKNOWN'",tid);
            db.exec("INSERT INTO receipt VALUES(?)",tid);
            db.exec("UPDATE ledger SET sent=sent+1 WHERE id=1");
        });
        times[4]=now()-t;
        check(number(db,"SELECT count(*) FROM task JOIN receipt ON receipt.id=task.id WHERE task.id=? AND state='SENT'",Long.toString(tid))==1,"receipt/task");
        check(number(db,"SELECT sent FROM ledger WHERE id=1")==tid,"ledger");
        t=now();
        tx(db,()->{
            db.exec("DELETE FROM receipt WHERE id=?",tid);
            db.exec("DELETE FROM task WHERE id=?",tid);
            db.exec("DELETE FROM message WHERE id IN (SELECT id FROM message ORDER BY id LIMIT 2)");
        });
        times[5]=now()-t;
        cycles++;
        for(int k=0;k<6;k++) times[6]+=times[k];
        if(record) for(int k=0;k<OPS.length;k++) raw(cap,phase,i,OPS[k],times[k]);
    }
    private void verify(Engine db,int cap) {
        check(number(db,"SELECT count(*) FROM message")==cap,"history capacity");
        check(number(db,"SELECT count(*) FROM task")==0,"task cleanup");
        check(number(db,"SELECT count(*) FROM receipt")==0,"receipt cleanup");
        check(number(db,"SELECT sent FROM ledger WHERE id=1")==cycles,"ledger count");
        try(Cursor c=db.query("PRAGMA foreign_key_check")) {check(!c.moveToFirst(),"foreign key check");}
    }
    private void rollback(Engine db,int cap) {
        long id=cap+2L*cycles+1;
        db.begin();
        try {insert(db,id,0); db.exec("INSERT INTO task VALUES(?,?, 'READY')",cycles+1,id);}
        finally {db.end();}
        check(number(db,"SELECT count(*) FROM message WHERE id=?",Long.toString(id))==0,"rollback history");
        verify(db,cap);
    }
    private void exceptionRollback(Engine db,int cap) {
        long id=cap+2L*cycles+1, tid=cycles+1;
        boolean rejected=false;
        try {
            tx(db,()->{
                insert(db,id,0);
                db.exec("INSERT INTO task VALUES(?,?,'READY')",tid,id);
                db.exec("INSERT INTO receipt VALUES(?)",tid);
                db.exec("UPDATE ledger SET sent=sent+1 WHERE id=1");
                // Duplicate primary key must fail after all four writes.
                db.exec("INSERT INTO receipt VALUES(?)",tid);
            });
        } catch(android.database.SQLException expected) {
            rejected=true;
        }
        check(rejected,"native constraint exception required");
        check(number(db,"SELECT count(*) FROM message WHERE id=?",Long.toString(id))==0,"exception rollback message");
        verify(db,cap);
        // Reuse the same database instance and the same identifiers.
        tx(db,()->{
            insert(db,id,0);
            db.exec("INSERT INTO task VALUES(?,?,'READY')",tid,id);
            db.exec("INSERT INTO receipt VALUES(?)",tid);
            db.exec("UPDATE ledger SET sent=sent+1 WHERE id=1");
        });
        check(number(db,"SELECT count(*) FROM task JOIN receipt ON receipt.id=task.id WHERE task.id=?",Long.toString(tid))==1,"post-exception commit");
        check(number(db,"SELECT sent FROM ledger WHERE id=1")==cycles+1,"post-exception ledger");
        tx(db,()->{
            db.exec("DELETE FROM receipt WHERE id=?",tid);
            db.exec("DELETE FROM task WHERE id=?",tid);
            db.exec("DELETE FROM message WHERE id=?",id);
            db.exec("UPDATE ledger SET sent=sent-1 WHERE id=1");
        });
        verify(db,cap);
        configuration.append("capacity=").append(cap).append(" exception_rollback=PASS same_instance_commit=PASS\n");
    }
    private void phase(Engine db,File file,int cap,String phase,int n) {
        snapshot(db,file,cap,phase,"start",0);
        long start=now();
        for(int i=0;i<n;i++) {
            cycle(db,cap,phase,i,true);
            if((i+1)%100==0) {
                verify(db,cap);
                snapshot(db,file,cap,phase,"cycle"+(i+1),now()-start);
                flush();
            }
        }
        verify(db,cap);
        db.begin();
        try {
            check(number(db,"PRAGMA wal_autocheckpoint")==1000,"writer checkpoint changed");
            check(number(db,"PRAGMA synchronous")==2,"writer sync changed");
            db.success();
        } finally {db.end();}
        snapshot(db,file,cap,phase,"end",now()-start);
        flush();
    }
    private void runCapacity(int cap) throws Exception {
        cycles=0;
        byte[] key=new byte[32];
        long t=now();
        new SecureRandom().nextBytes(key);
        raw(cap,"init",0,"keygen",now()-t);
        File file=File.createTempFile("perf-", ".db",getTargetContext().getNoBackupFilesDir());
        try {
            t=now();
            try(Engine db=new Engine(file,key)) {
                raw(cap,"init",0,"open",now()-t);
                t=now(); configure(db,cap); schema(db); raw(cap,"init",0,"configure_schema",now()-t);
                t=now();
                tx(db,()->{for(int i=1;i<=cap;i++) insert(db,i,(i-1)%20);});
                raw(cap,"init",0,"seed",now()-t);
                verify(db,cap);
                snapshot(db,file,cap,"init","seeded",0);
                for(int i=0;i<WARMUP;i++) cycle(db,cap,"warmup",i,false);
                verify(db,cap);
                phase(db,file,cap,"steady",SAMPLES);
                if(cap==10000) phase(db,file,cap,"sustained",SUSTAINED);
                rollback(db,cap);
                exceptionRollback(db,cap);
                snapshot(db,file,cap,"verify","before_close",0);
            }
            t=now();
            try(Engine db=new Engine(file,key)) {
                long reopen=now()-t;
                t=now();
                verify(db,cap);
                check("ok".equals(scalar(db,"PRAGMA integrity_check")),"integrity check");
                raw(cap,"verify",0,"reopen",reopen);
                raw(cap,"verify",0,"integrity",now()-t);
                snapshot(db,file,cap,"verify","reopened",0);
            }
            flush();
        } finally {
            Arrays.fill(key,(byte)0);
            file.delete(); new File(file+"-wal").delete(); new File(file+"-shm").delete();
        }
    }
    @Override public void onStart() {
        Bundle out=new Bundle();
        try {
            check(repeat>=1&&repeat<=3,"repeat");
            File base=getTargetContext().getFilesDir();
            try(PrintWriter s=new PrintWriter(new File(base,"r1-03-"+repeat+"-samples.csv"));
                PrintWriter m=new PrintWriter(new File(base,"r1-03-"+repeat+"-metrics.csv"))) {
                samples=s;metrics=m;
                s.println("repeat,capacity,phase,iteration,operation,ns");
                m.println("repeat,capacity,phase,point,history_rows,db_bytes,wal_bytes,java_heap_bytes,native_heap_bytes,pss_kib,elapsed_ns");
                Random generator=new Random(20261226L);
                for(int i=0;i<bodies.length;i++) {
                    StringBuilder body=new StringBuilder();
                    for(int k=0;k<512;k++) body.append((char)('a'+generator.nextInt(26)));
                    bodies[i]=body.toString();
                }
                long t=now(); Engine.load(); raw(-1,"init",0,"load",now()-t);
                try {
                    for(int index=0;index<CAPACITIES.length;index++)
                        runCapacity(CAPACITIES[repeat==2?CAPACITIES.length-1-index:index]);
                } finally { flush(); }
            }
            out.putString("stream",configuration+"RT01_PERF_OK repeat="+repeat+" api="+Build.VERSION.SDK_INT+" abi="+Build.SUPPORTED_ABIS[0]+"\n");
            finish(Activity.RESULT_OK,out);
        } catch(Throwable failure) {
            out.putString("stream",configuration+"RT01_PERF_FAIL\n"+android.util.Log.getStackTraceString(failure));
            finish(Activity.RESULT_CANCELED,out);
        }
    }
}
