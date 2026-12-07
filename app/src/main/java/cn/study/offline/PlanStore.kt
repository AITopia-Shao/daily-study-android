package cn.study.offline

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import android.util.AtomicFile
import java.io.*
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

internal typealias Book = WorkbookCodec.Workbook
internal typealias Task = WorkbookCodec.Task
internal typealias Node = WorkbookCodec.Node
internal typealias Entry = WorkbookCodec.Record

/** SQL is an atomic change journal over the original workbook. No imported XLSX is rewritten in place. */
internal class PlanStore(private val ctx: Context) : SQLiteOpenHelper(ctx, "study.sqlite", null, 2) {
    private val cacheQueue = Executors.newSingleThreadExecutor()
    private val serial = AtomicLong(0L)
    private val renderLock = Any()
    @Volatile private var renderedVersion = -1L
    // Worksheet-derived properties are published as whole snapshots after validation/commit.
    lateinit var book: Book; private set
    var entries: Map<String,Entry> = emptyMap(); private set
    var gates: Map<String,String> = emptyMap(); private set
    var dated: Map<String,String> = emptyMap(); private set
    var archived: Map<String,Entry> = emptyMap(); private set
    var lastCacheError: String? = null; private set
    var demo = false; private set
    private lateinit var baseFile: File
    data class Candidate(val bytes: ByteArray, val w: Book, val conflicts: Int, val removed: Int)
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE records(id TEXT PRIMARY KEY,status TEXT NOT NULL,note TEXT NOT NULL,updated TEXT NOT NULL)")
        db.execSQL("CREATE TABLE gates(name TEXT PRIMARY KEY,value TEXT NOT NULL)")
        extra(db)
    }
    private fun extra(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS dated(node TEXT PRIMARY KEY,value TEXT NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS meta(k TEXT PRIMARY KEY,v TEXT NOT NULL)")
    }
    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
        if(old==1 && new==2) extra(db) else throw IOException("暂不支持升级：请先保留旧备份")
    }
    private val dir get() = File(ctx.filesDir,"plans-v2").apply { mkdirs() }
    private fun meta(k:String):String? = readableDatabase.rawQuery("SELECT v FROM meta WHERE k=?", arrayOf(k)).use { if(it.moveToFirst()) it.getString(0) else null }
    private fun writeMeta(db:SQLiteDatabase,k:String,v:String) {db.execSQL("INSERT OR REPLACE INTO meta(k,v) VALUES(?,?)",arrayOf(k,v))}
    private fun sha(arr:ByteArray):String = MessageDigest.getInstance("SHA-256").digest(arr).joinToString("") { "%02x".format(it.toInt() and 255) }
    private fun fileFor(bytes:ByteArray):File {
        val dst=File(dir,sha(bytes)+".xlsx")
        if(!dst.exists()) writeAtomic(dst,bytes)
        return dst
    }
    private fun writeAtomic(dst:File,bytes:ByteArray) {
        val f=AtomicFile(dst);val stream=f.startWrite()
        try { stream.write(bytes);f.finishWrite(stream) } catch(e:Throwable){ f.failWrite(stream);throw e }
    }
    @Synchronized fun open(){
        if(::book.isInitialized)return
        val name=meta("book")
        demo=meta("imported")==null
        baseFile=if(name!=null) File(dir,name) else ctx.assets.open("starter.xlsx").use { fileFor(readLimited(it)) }
        book=WorkbookCodec.read(baseFile.readBytes()); if(name==null) writeMeta(writableDatabase,"book",baseFile.name)
        reload()
        if(allEntries().isNotEmpty() || pairs("dated","node").isNotEmpty() || pairs("gates","name").isNotEmpty())cacheLater()
    }
    private fun allEntries():LinkedHashMap<String,Entry> {
        val result=linkedMapOf<String,Entry>()
        readableDatabase.rawQuery("SELECT id,status,note FROM records ORDER BY updated DESC",null).use { c->while(c.moveToNext())result[c.getString(0)]=Entry(c.getString(1),c.getString(2)) }
        return result
    }
    private fun pairs(table:String,k:String):LinkedHashMap<String,String> {
        val result=linkedMapOf<String,String>(); readableDatabase.rawQuery("SELECT "+k+",value FROM "+table,null).use{c->while(c.moveToNext())result[c.getString(0)]=c.getString(1)};return result
    }
    private fun reload(){
        val base=book.records.toMutableMap();val local=allEntries(); val ids=book.tasks.mapTo(HashSet()){it.id}
        archived=book.archivedRecords.toMutableMap().apply{putAll(local.filterKeys{it !in ids})}.filterKeys{it !in ids};base.putAll(local.filterKeys{it in ids});entries=base
        val gl=book.legacyResults.toMutableMap(); gl.putAll(pairs("gates","name"));gates=gl
        val d=book.datedResults.toMutableMap();d.putAll(pairs("dated","node"))
        for(n in book.nodes) if(n.primary && n.gate.isNotBlank())d[n.id]=gl[n.gate]?:"待定"
        dated=d
    }
    fun rec(t:Task)=entries[t.id]?:t.record
    private fun putRecord(db:SQLiteDatabase,id:String,s:String,n:String,stamp:String=System.currentTimeMillis().toString()){
        db.execSQL("INSERT OR REPLACE INTO records(id,status,note,updated) VALUES(?,?,?,?)",arrayOf(id,s,n,stamp))
    }
    @Synchronized fun edit(id:String,s:String,n:String) {
        require(id in book.tasks.map { it.id } && s in listOf("未开始","进行中","已完成") && n.length<=32767){"记录或笔记长度无效"}
        putRecord(writableDatabase,id,s,n);entries=entries.toMutableMap().apply{put(id,Entry(s,n))};cacheLater()
    }
    @Synchronized fun setResult(node:Node,v:String) {
        require(node.gate.isNotBlank() && v in WorkbookCodec.options(node.gate)){"结果选项无效"}
        val db=writableDatabase;db.beginTransaction()
        try {db.execSQL("INSERT OR REPLACE INTO dated(node,value) VALUES(?,?)",arrayOf(node.id,v))
            if(node.primary) db.execSQL("INSERT OR REPLACE INTO gates(name,value) VALUES(?,?)",arrayOf(node.gate,v))
            db.setTransactionSuccessful()
        }finally {db.endTransaction()}
        reload();cacheLater()
    }
    companion object {
        @Volatile private var current:PlanStore?=null
        fun get(ctx:Context):PlanStore=current?:synchronized(this){current?:PlanStore(ctx.applicationContext).also{current=it}}
        fun readLimited(i:InputStream):ByteArray {
            val o=ByteArrayOutputStream();val block=ByteArray(32768)
            while(true){val n=i.read(block);if(n<0)break;if(o.size()+n>16*1024*1024)throw IOException("文件超过 16 MiB");o.write(block,0,n)}
            return o.toByteArray()
        }
    }
    @Synchronized fun candidate(uri:Uri):Candidate {
        val raw=ctx.contentResolver.openInputStream(uri)?.use {readLimited(it)}?:throw IOException("无法打开文档")
        val w=WorkbookCodec.read(raw);val local=rememberedRecords()
        val byId=w.tasks.associateBy {it.id}
        val conflicts=local.count{(id,r)-> val q=byId[id]?.record;q!=null&&(q.status!=r.status||q.note!=r.note) }
        return Candidate(raw,w,conflicts,local.keys.count {it !in byId})
    }
    private fun rememberedRecords():Map<String,Entry>{
        val kept=linkedMapOf<String,Entry>();kept.putAll(book.archivedRecords)
        for((id,r) in book.records)if(r.status!="未开始"||r.note.isNotEmpty())kept[id]=r
        kept.putAll(allEntries());return kept
    }
    @Synchronized fun applyCandidate(c:Candidate,preferFile:Boolean){
        val next=fileFor(c.bytes);val db=writableDatabase;db.beginTransaction()
        try {
            // Preserve workbook-originated notes even when a later plan removes their IDs.
            val ids=c.w.tasks.mapTo(HashSet()){it.id}
            for((id,r) in rememberedRecords()) {
                if(!preferFile || (id !in ids && id !in c.w.archivedRecords)) putRecord(db,id,r.status,r.note)
            }
            for(n in book.nodes.filter{it.gate.isNotEmpty()}) {
                val old=dated[n.id]?:continue
                if(old!="待定" && (!preferFile || c.w.nodes.none{it.id==n.id})) {
                    db.execSQL("INSERT OR REPLACE INTO dated(node,value) VALUES(?,?)",arrayOf(n.id,old))
                    if(n.primary && c.w.nodes.any{it.id==n.id && it.primary}) db.execSQL("INSERT OR REPLACE INTO gates(name,value) VALUES(?,?)",arrayOf(n.gate,old))
                }
            }
            if(preferFile) {
                for(id in (ids+c.w.archivedRecords.keys)) db.delete("records","id=?",arrayOf(id))
                for(n in c.w.nodes) db.delete("dated","node=?",arrayOf(n.id))
                db.delete("gates",null,null)
            } else {
                // A legacy switch applies to one primary sitting only. Do not attach an old result to a rescheduled exam.
                for(newN in c.w.nodes.filter{it.primary}) {
                    if(book.nodes.none {it.primary && it.id==newN.id && it.gate==newN.gate}) db.delete("gates","name=?",arrayOf(newN.gate))
                }
            }
            writeMeta(db,"book",next.name);writeMeta(db,"imported","1");db.setTransactionSuccessful()
        } finally{db.endTransaction()}
        baseFile=next;demo=false;book=c.w;reload();cacheLater()
    }
    // Serialize pending changes in memory, then atomically publish a workbook snapshot. Export never relies on a stale cache.
    private fun cacheLater(){
        val n=serial.incrementAndGet(); cacheQueue.execute {
            if(n==serial.get()) try { snapshot();lastCacheError=null }
            catch(e:Exception){lastCacheError=e.localizedMessage}
            catch(e:OutOfMemoryError){lastCacheError="文件过大；原任务记录仍在本机"}
        }
    }
    private data class Frame(val n:Long,val w:Book,val rec:Map<String,Entry>,val gate:Map<String,String>,val node:Map<String,String>,val archive:Map<String,Entry>)
    private fun snapshot():ByteArray = synchronized(renderLock) {
        val file=File(dir,"current.xlsx")
        val f=synchronized(this) frame@ {
            val n=serial.get()
            if(renderedVersion==n && file.isFile) return@frame null
            val ids=book.records.keys;val nodes=book.nodes.mapTo(HashSet()){it.id}
            Frame(n,book,allEntries().filterKeys{it in ids},pairs("gates","name"),pairs("dated","node").filterKeys{it in nodes},archived)
        }
        if(f==null) file.readBytes() else {
            val bytes=WorkbookCodec.export(f.w,f.rec,f.gate,f.node,f.archive)
            if(serial.get()==f.n){writeAtomic(file,bytes);renderedVersion=f.n}
            bytes
        }
    }
    fun exportBytes():ByteArray=snapshot()
    fun sendXlsx(uri:Uri) {
        val data=exportBytes(); val fd=ctx.contentResolver.openOutputStream(uri,"wt")?:throw IOException("无写入权限")
        fd.use{it.write(data);it.flush()}
    }
}
