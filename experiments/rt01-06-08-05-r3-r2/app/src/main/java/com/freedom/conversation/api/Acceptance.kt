package com.freedom.conversation.api

import android.app.Instrumentation
import android.os.Bundle
import android.os.SystemClock
import android.database.sqlite.SQLiteDatabase

class Acceptance : Instrumentation() {
    private var mode = ""
    private lateinit var owner: ConversationData
    private lateinit var db: SQLiteDatabase
    private val platform = "synthetic"
    private val hash = "a".repeat(64)
    private val now get() = System.currentTimeMillis()
    private val fresh get() = now - 1000
    private val old get() = now - RETENTION_MS - 60_000
    private val results = mutableListOf<String>()
    override fun onCreate(arguments: Bundle) {
        super.onCreate(arguments)
        mode = arguments.getString("mode", "initial")
        start()
    }
    private fun s(id: String) = ConversationScope(platform, id)
    private fun args(s: ConversationScope) = arrayOf(s.platform,s.accountId,s.contactId,s.conversationId)
    private fun scalar(sql: String, vararg args: String): Long =
        db.rawQuery(sql, args.map { it }.toTypedArray()).use { check(it.moveToFirst()); it.getLong(0) }
    private fun strings(sql: String, vararg args: String): List<String> =
        db.rawQuery(sql, args.map { it }.toTypedArray()).use { c -> buildList { while(c.moveToNext()) add(c.getString(0)) } }
    private fun n(table: String) = scalar("SELECT COUNT(*) FROM $table")
    private fun has(id: String) = scalar("SELECT COUNT(*) FROM message WHERE stable_message_id=?",id)==1L
    private fun tx(block: () -> Unit) {
        db.beginTransaction()
        try { block(); db.setTransactionSuccessful() } finally { db.endTransaction() }
    }
    private fun reset() = tx {
        for (table in listOf("reply_task","conversation_history","visit_checkpoint","private_reply_ledger")) db.execSQL("DELETE FROM $table")
    }
    private fun history(s: ConversationScope, at: Long = fresh) =
        db.execSQL("INSERT INTO conversation_history VALUES(?,?,?,?,?)", arrayOf(*args(s),at))
    private fun message(s: ConversationScope, id: String, at: Long=fresh) =
        db.execSQL("""INSERT INTO message(platform,account_id,contact_id,conversation_id,observation_id,row_index,visual_identity,content_revision,stable_message_id,direction,direction_evidence,kind,quality,raw_text,text_projection,observed_at,projection_coverage)
            VALUES(?,?,?,?,?,0,?,?,?,'INCOMING','synthetic','TEXT','VERIFIED','fixture','fixture',?,'COMPLETE')""", arrayOf(*args(s),"obs-$id","visual-$id",hash,id,at))
    private fun task(s: ConversationScope,id: String,at: Long=fresh,state:String="PENDING",generation:String?=null,visit:String=id) =
        db.execSQL("INSERT INTO reply_task VALUES(?,?,?,?,?,?,?,?,?,?)",arrayOf(*args(s),id,visit,state,at,at,generation))
    private fun target(s:ConversationScope,task:String,index:Int,id:String,rejected:Int=0) =
        db.execSQL("INSERT INTO reply_target(platform,account_id,contact_id,conversation_id,task_id,target_index,message_id,revision,rejected) VALUES(?,?,?,?,?,?,?,?,?)",arrayOf(*args(s),task,index,id,hash,rejected))
    private fun segment(s:ConversationScope,task:String,index:Int,state:String) {
        val d = if(state=="PREPARED") null else "dispatch-$task-$index"
        db.execSQL("INSERT INTO reply_segment VALUES(?,?,?,?,?,?,?,?,?,?,?)",
            arrayOf(*args(s),task,index,hash,state,d,if(state=="CONFIRMED") d else null,if(state=="CONFIRMED") null else "fixture"))
    }
    private fun evidence(id: String) = MessageEvidence("run-$id",0,"visual-$id",hash,id,Direction.INCOMING,"synthetic",Kind.TEXT,Quality.VERIFIED,"fixture","fixture",now)
    private fun append(s:ConversationScope,id:String) = owner.recordAppended(s,listOf(evidence(id)))
    private fun enqueue(s:ConversationScope,id:String): ReplyTask {
        val row=evidence(id)
        return owner.enqueue(s,id,listOf(row),listOf(row)).first
    }
    private fun capacity(block:()->Unit) {
        try { block(); error("expected CAPACITY") }
        catch(e:ConversationDataException) { check(e.code==DataError.CAPACITY) { "expected CAPACITY got ${e.code}: ${e.cause}" } }
    }
    private fun visit(id:String, who:String="private-messages") = VisitCheckpoint(who,platform,id,hash,hash)
    private fun bound(s:ConversationScope,id:String,who:String="private-messages") = owner.bindVisit(owner.rememberVisit(visit(id,who)),s.contactId)
    private fun ledger(s:ConversationScope,count:Int=1) = db.execSQL("INSERT INTO private_reply_ledger VALUES(?,?,?,?,?,0,0,NULL)",arrayOf(*args(s),count))
    private fun prepareSend(s:ConversationScope,id:String) {
        bound(s,id)
        enqueue(s,id)
        owner.prepare(s,id,listOf("synthetic reply"),ReplyTask.Generation.REMOTE)
        owner.recordSendUnknown(s,id,0,"receipt-$id")
    }
    private fun test(id:String, block:()->String) {
        val start=SystemClock.elapsedRealtime()
        try { val detail=block(); results.add("$id PASS ${SystemClock.elapsedRealtime()-start}ms $detail") }
        catch(t:Throwable) { results.add("$id FAIL ${SystemClock.elapsedRealtime()-start}ms ${t.stackTraceToString()}") }
    }
    override fun onStart() {
        super.onStart()
        try {
            owner=ConversationData.forProcess(targetContext)
            val field=ConversationData::class.java.getDeclaredField("database\$delegate")
            field.isAccessible=true
            db=(field.get(owner) as Lazy<*>).value as SQLiteDatabase
            if(mode=="reopen") {
                test("T11") {
                    check(owner.pendingVisits("private-messages",platform).single().taskId=="reopen")
                    check(owner.replyFacts(s("reopen"),"reopen")?.state==TaskState.PENDING)
                    check(owner.taskContext(s("reopen"),"reopen").isNotEmpty())
                    check(n("message")==3L && n("reply_target")==2L)
                    check(has("reopen-protected") && has("reopen-recent") && !has("reopen-stale"))
                    append(s("reopen"),"reopen-next")
                    check(owner.taskContext(s("reopen"),"reopen").isNotEmpty())
                    check(n("message")==4L && has("reopen-recent") && has("reopen-next") && has("reopen-protected"))
                    check(strings("PRAGMA integrity_check")==listOf("ok"))
                    check(strings("PRAGMA foreign_key_check").isEmpty())
                    check(scalar("PRAGMA user_version")==1L)
                    check(scalar("SELECT COUNT(*) FROM sqlite_master WHERE name='reply_target_message_id'")==1L)
                    check(strings("PRAGMA journal_mode").single().equals("wal",true))
                    tx {
                        check(scalar("PRAGMA synchronous")==2L && scalar("PRAGMA foreign_keys")==1L) { "writer synchronous=${scalar("PRAGMA synchronous")} foreign_keys=${scalar("PRAGMA foreign_keys")}" }
                    }
                    val file=java.io.File(targetContext.noBackupFilesDir,"conversation-native.db")
                    check(file.inputStream().use { ByteArray(16).also { bytes -> check(it.read(bytes)==16) } }.contentEquals("SQLite format 3\u0000".toByteArray()))
                    results.add("SQLITE_VERSION ${strings("SELECT sqlite_version()").single()} native_header=true")
                    "new process pid=${android.os.Process.myPid()} marker and task/context persisted; integrity=ok fk=0 WAL FULL index present"
                }
            } else {
                test("T01") {
                    reset(); val a=s("a")
                    tx { history(a); repeat(2000){message(a,"m$it")}; task(a,"p"); target(a,"p",0,"m0") }
                    append(a,"new")
                    check(n("message")==2000L && has("m0") && !has("m1") && has("new") && has("m2"))
                    "2001->2000 protected oldest m0 retained; m1 removed"
                }
                test("T02") {
                    reset()
                    tx { repeat(512){ val a=s("h$it"); history(a,fresh+it); message(a,"m$it") } }
                    append(s("new"),"new")
                    check(n("conversation_history")==512L && n("message")==512L && !has("m0") && has("new"))
                    "513->512 histories; oldest history cascade removed"
                }
                test("T03") {
                    reset(); val a=s("protected")
                    tx { history(a); repeat(2000){ i -> message(a,"m$i"); if(i%30==0) task(a,"p${i/30}"); target(a,"p${i/30}",i%30,"m$i") } }
                    capacity { enqueue(s("new"),"new") }
                    check(n("message")==2000L && n("reply_target")==2000L && n("reply_task")==67L && n("conversation_history")==1L)
                    check(strings("SELECT stable_message_id FROM message ORDER BY id")==List(2000){"m$it"})
                    check(owner.replyFacts(s("new"),"new")==null)
                    "all 2001 rows protected; capacity rollback retained every old row and no new task"
                }
                test("T04") {
                    reset()
                    val expired=s("expired"); val unknown=s("unknown"); val partial=s("partial"); val protected=s("bound")
                    val terminal=s("terminal"); val completed=s("done"); val active=s("active")
                    bound(protected,"bound","received-greetings")
                    tx {
                        for(a in listOf(expired,unknown,partial,protected,terminal,completed,active)) { history(a,old); message(a,"m-${a.contactId}",old) }
                        for(a in listOf(expired,unknown,partial,protected,terminal,completed,active)) {
                            val id=a.contactId
                            task(a,id,if(a==active) fresh else old,when(a){unknown->"SEND_UNKNOWN";completed->"COMPLETED";else->"PENDING"},if(a==terminal)"SAFETY_REJECTED" else null)
                            target(a,id,0,"m-$id",if(a==terminal)1 else 0)
                        }
                        segment(unknown,"unknown",0,"SEND_UNKNOWN")
                        segment(partial,"partial",0,"CONFIRMED"); segment(partial,"partial",1,"PREPARED")
                        segment(completed,"done",0,"CONFIRMED")
                        val f=s("fresh"); history(f); repeat(1993){message(f,"f$it")}
                    }
                    append(s("fresh"),"new")
                    check(owner.replyFacts(expired,"expired")==null && owner.replyFacts(completed,"done")==null && owner.replyFacts(terminal,"terminal")==null)
                    check(owner.replyFacts(unknown,"unknown")?.state==TaskState.SEND_UNKNOWN)
                    check(owner.replyFacts(partial,"partial")?.segments?.first()?.state==SegmentState.CONFIRMED)
                    check(owner.replyFacts(protected,"bound")!=null && owner.taskContext(protected,"bound").isNotEmpty())
                    check(owner.taskContext(active,"active").isNotEmpty())
                    check(!has("m-expired") && !has("m-done") && !has("m-terminal") && !has("m-unknown") && !has("m-partial") && has("m-bound") && has("m-active") && has("new"))
                    check(n("message")==1996L)
                    // Fixed-time boundary through the actual private production SQL, not duplicated SQL.
                    val clock=now; val edge=s("edge")
                    tx { task(edge,"at-cutoff",clock-RETENTION_MS); task(edge,"after-cutoff",clock-RETENTION_MS+1) }
                    val expire=ConversationData::class.java.getDeclaredMethod("expireTasks",SQLiteDatabase::class.java,ConversationScope::class.java,Long::class.javaPrimitiveType)
                    expire.isAccessible=true
                    tx { expire.invoke(owner,db,edge,clock) }
                    check(scalar("SELECT COUNT(*) FROM reply_task WHERE task_id='at-cutoff'")==0L)
                    check(scalar("SELECT COUNT(*) FROM reply_task WHERE task_id='after-cutoff'")==1L)
                    "inclusive cutoff verified; expiry before trim: expired unbound/completed/terminal tasks released; unknown/partial/bound/active task retained; generation input distinguished"
                }
                test("T05") {
                    reset(); val a=s("current")
                    tx {
                        history(a,old); message(a,"protected",old); message(a,"stale",old); task(a,"p"); target(a,"p",0,"protected")
                        val b=s("other"); history(b,old); message(b,"other-stale",old); message(b,"other-fresh")
                        val f=s("fresh"); history(f); repeat(1996){message(f,"f$it")}
                    }
                    // Current scoped expiry first removes stale; insert two rows to force pressure.
                    owner.recordAppended(a,listOf(evidence("new1"),evidence("new2")))
                    check(n("message")==2000L && has("protected") && !has("stale") && !has("other-stale") && has("other-fresh") && has("new1") && has("new2"))
                    check(owner.taskContext(a,"p").isNotEmpty())
                    val afterRead=listOf(has("new1"),has("new2"))
                    check(afterRead==listOf(true,true)) { "regression: fresh current observations lost after taskContext: $afterRead" }
                    // No capacity pressure: repeated actual write and read must preserve recent observations.
                    reset()
                    val clock=now; val cutoff=clock-RETENTION_MS
                    val edge=s("edge"); val empty=s("empty")
                    tx {
                        history(a,old); message(a,"protected",old); task(a,"p"); target(a,"p",0,"protected")
                        message(a,"stale",old); message(a,"recent")
                        history(edge,fresh); message(edge,"at-cutoff",cutoff); message(edge,"after-cutoff",cutoff+1)
                        message(edge,"future",clock+1000)
                        history(empty,fresh); message(empty,"expired-only",old)
                    }
                    val expire=ConversationData::class.java.getDeclaredMethod("expireHistory",SQLiteDatabase::class.java,ConversationScope::class.java,Long::class.javaPrimitiveType)
                    expire.isAccessible=true
                    tx { expire.invoke(owner,db,edge,clock); expire.invoke(owner,db,empty,clock) }
                    check(!has("at-cutoff") && has("after-cutoff") && has("future"))
                    check(!has("expired-only") && scalar("SELECT COUNT(*) FROM conversation_history WHERE contact_id='empty'")==0L)
                    append(a,"again"); check(owner.taskContext(a,"p").isNotEmpty())
                    append(a,"again2"); check(owner.taskContext(a,"p").isNotEmpty())
                    check(has("protected") && !has("stale") && has("recent") && has("again") && has("again2"))
                    check(scalar("SELECT first_recorded_at FROM conversation_history WHERE contact_id='current'")<=cutoff)
                    "pressure current/other recent survive; original read regression=$afterRead; repeated writes/reads preserve recent; exact cutoff inclusive and fresh history with expired-only row removed; original capacity age unchanged"
                }
                test("T06") {
                    reset(); val a=s("seed")
                    tx { repeat(1023){ task(a,"t$it") } }
                    enqueue(s("new"),"new")
                    check(n("reply_task")==1024L)
                    capacity { enqueue(s("reject"),"reject") }
                    check(n("reply_task")==1024L && owner.replyFacts(s("reject"),"reject")==null)
                    check(n("message")==1L)
                    tx { db.execSQL("UPDATE reply_task SET created_at=?,updated_at=? WHERE task_id='t0'",arrayOf(old,old)) }
                    enqueue(s("replacement"),"replacement")
                    check(n("reply_task")==1024L && owner.replyFacts(a,"t0")==null)
                    "1023->1024; 1025 rejected; expired task released for replacement"
                }
                test("T07") {
                    reset()
                    tx { repeat(511){db.execSQL("INSERT INTO visit_checkpoint VALUES(?,?,?,?,?,NULL)",arrayOf("private-messages",platform,"v$it",hash,hash))} }
                    val v=owner.rememberVisit(visit("last")); check(n("visit_checkpoint")==512L)
                    capacity { owner.rememberVisit(visit("reject")) }
                    check(owner.rememberVisit(v)==v)
                    val b=owner.bindVisit(v,"peer"); check(owner.clearVisit(b))
                    owner.rememberVisit(visit("replacement"))
                    check(n("visit_checkpoint")==512L && owner.pendingVisits("private-messages",platform).none{it.taskId=="reject"})
                    "512 limit; idempotency and bind/clear/replacement passed"
                }
                test("T08") {
                    reset()
                    tx { repeat(8191){ledger(s("l$it"))} }
                    val a=s("last"); prepareSend(a,"last"); owner.recordSent(a,"last",0,"receipt-last")
                    check(n("private_reply_ledger")==8192L && owner.privateReplyProgress(a).count==1)
                    val b=s("reject"); prepareSend(b,"reject")
                    capacity { owner.recordSent(b,"reject",0,"receipt-reject") }
                    val r=owner.replyFacts(b,"reject")!!
                    check(r.state==TaskState.SEND_UNKNOWN && r.segments.single().state==SegmentState.SEND_UNKNOWN && r.segments.single().receiptId==null && r.segments.single().originalText=="synthetic reply")
                    check(n("private_reply_ledger")==8192L && owner.privateReplyProgress(b).count==0)
                    prepareSend(a,"again"); owner.recordSent(a,"again",0,"receipt-again")
                    owner.recordSent(a,"again",0,"receipt-again")
                    check(owner.privateReplyProgress(a).count==2 && n("private_reply_ledger")==8192L)
                    "8192 ledger limit; rejected receipt atomically rolled back; existing ledger increments once"
                }
                test("T09") {
                    reset(); val a=s("plan")
                    tx { history(a); repeat(2000){message(a,"m$it")}; task(a,"p"); target(a,"p",0,"m0") }
                    val method=ConversationData::class.java.getDeclaredMethod("generationInput",Boolean::class.javaPrimitiveType)
                    method.isAccessible=true
                    fun plan(scoped:Boolean):List<String> {
                        val sql=method.invoke(owner,scoped) as String
                        return db.rawQuery("EXPLAIN QUERY PLAN SELECT COUNT(*) FROM message WHERE platform=? AND account_id=? AND contact_id=? AND conversation_id=? AND NOT $sql",args(a)).use { c -> buildList { while(c.moveToNext()) add(c.getString(3)) } }
                    }
                    val global=plan(false); val scoped=plan(true)
                    check(global.any{it.contains("reply_target_message_id")}) { global.toString() }
                    fun searches(plan:List<String>, alias:String) = plan.any { Regex("\\bSEARCH (?:TABLE \\S+ AS )?$alias\\b").containsMatchIn(it) }
                    check(searches(global,"s") && searches(scoped,"s")) { "global=$global scoped=$scoped" }
                    check(searches(scoped,"r")) { scoped.toString() }
                    val indices=strings("SELECT name FROM sqlite_master WHERE type='index' AND sql IS NOT NULL ORDER BY name")
                    check(indices==listOf("message_scope_order","reply_target_message_id","reply_target_reserved","reply_task_visit"))
                    "global=$global scoped=$scoped indexes=$indices"
                }
                test("T10") {
                    reset()
                    tx {
                        repeat(4){i -> val a=s("h$i"); history(a,fresh+i); repeat(500){message(a,"m-$i-$it")} }
                    }
                    val a=s("h3")
                    owner.recordAppended(a,List(1100){evidence("new-$it")})
                    check(n("message")==2000L && n("conversation_history")==2L && !has("m-0-499") && !has("m-1-499"))
                    check(!has("m-2-99") && has("m-2-100") && has("m-3-0") && has("new-1099"))
                    "cursor across two deleted histories and third partial trim; exact row boundary"
                }
                test("REOPEN_SETUP") {
                    reset(); val a=s("reopen")
                    tx { history(a,old); message(a,"reopen-protected",old); task(a,"old-p"); target(a,"old-p",0,"reopen-protected") }
                    bound(a,"reopen"); enqueue(a,"reopen"); append(a,"reopen-recent")
                    check(n("message")==3L && n("reply_target")==2L && has("reopen-recent"))
                    tx { message(a,"reopen-stale",old) }
                    check(n("message")==4L)
                    check(strings("PRAGMA integrity_check")==listOf("ok"))
                    "pid=${android.os.Process.myPid()} persisted marker before external force-stop"
                }
            }
        } catch(t:Throwable) { results.add("INITIALIZATION FAIL ${t.stackTraceToString()}") }
        val report=results.joinToString("\n")
        val b=Bundle().apply { putString("stream","\n"+report+"\n") }
        finish(if(results.any{it.contains(" FAIL ")} || results.isEmpty()) 1 else -1,b)
    }
}
