package cn.travelmeter

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import cn.travelmeter.core.*
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.Writer
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class Trip(
    val id: Long, val title: String, val mode: Mode, val start: Long, val mono: Long,
    val end: Long? = null, val duration: Long = 0, val stats: Stats = Stats(),
    val interrupted: Boolean = false
)
data class Segment(val id: String, val route: String?, val category: String, val start: Long, val end: Long)
data class Detail(val samples: List<Sample>, val events: List<Passage>, val segments: List<Segment>,
                  val notes: List<SpeedNote>,val modes: List<ModeChange>)
data class Pack(val title: String, val count: Int, val center: Geo)
private val stamp = DateTimeFormatter.ofPattern("MM月dd日 HH:mm").withZone(ZoneId.systemDefault())

private inline fun <T> SQLiteDatabase.atomic(block: () -> T): T {
    beginTransaction()
    return try { block().also { setTransactionSuccessful() } } finally { endTransaction() }
}

private fun <T> Cursor.rows(read: (Cursor) -> T): List<T> = use {
    buildList { while (it.moveToNext()) add(read(it)) }
}

/** DB access lives on one worker. The UI observes immutable values, never a live cursor. */
class Store(private val context: Context) : SQLiteOpenHelper(context,"travelmeter.db",null,3) {
    private val cache = android.util.LruCache<Long,Way>(2800)
    // Negative keys in the bundled index keep imported pack row IDs independent.
    private val rail by lazy { openAtlas("corridors","v3") }
    private val capital by lazy { openAtlas("capital","v5-3") }
    private val west by lazy { openAtlas("west","v6") }
    private val national by lazy { openAtlas("national","v13") }
    private val nationalSource by lazy {
        national.rawQuery("SELECT source FROM origin",null).rows { it.getString(0) }.single()
    }
    private val pending by lazy {
        national.rawQuery("SELECT ref FROM suppressed",null).rows { it.getString(0) }.toSet()
    }
    private val shared by lazy {
        national.rawQuery("SELECT ref,routes FROM shared",null).rows {
            it.getString(0) to it.getString(1).split('|')
        }.toMap()
    }
    private val excluded by lazy {
        capital.rawQuery("SELECT ref FROM excluded",null).rows { it.getString(0) }.toSet() -
            national.rawQuery("SELECT ref FROM released",null).rows { it.getString(0) }.toSet()
    }
    private fun openAtlas(asset: String, version: String): SQLiteDatabase {
        val target=File(context.noBackupFilesDir,"$asset-$version.db")
        if (!target.exists()) {
            val temp=File(target.parentFile,"$asset.tmp")
            context.assets.open("$asset.db").use { input ->
                temp.outputStream().use { output -> input.copyTo(output); output.fd.sync() }
            }
            check(temp.renameTo(target))
        }
        return SQLiteDatabase.openDatabase(target.path,null,SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
    }

    override fun onConfigure(db: SQLiteDatabase) { db.setForeignKeyConstraintsEnabled(true) }
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE trips(id INTEGER PRIMARY KEY AUTOINCREMENT,title TEXT,mode TEXT,
            start INTEGER,mono INTEGER,finish INTEGER,duration INTEGER,stats TEXT,interrupted INTEGER DEFAULT 0)""")
        db.execSQL("""CREATE TABLE fixes(trip INTEGER REFERENCES trips ON DELETE CASCADE,seq INTEGER,
            data TEXT,split INTEGER,PRIMARY KEY(trip,seq))""")
        db.execSQL("""CREATE TABLE passages(trip INTEGER REFERENCES trips ON DELETE CASCADE,
            way TEXT,entered INTEGER,data TEXT,PRIMARY KEY(trip,way,entered))""")
        db.execSQL("""CREATE TABLE segments(trip INTEGER REFERENCES trips ON DELETE CASCADE,
            seq INTEGER,way TEXT,route TEXT,kind TEXT,entered INTEGER,lastSeen INTEGER,PRIMARY KEY(trip,seq))""")
        db.execSQL("CREATE TABLE pack(title TEXT,count INTEGER,lat REAL,lon REAL)")
        db.execSQL("CREATE TABLE ways(id INTEGER PRIMARY KEY,data TEXT)")
        db.execSQL("CREATE TABLE cells(cell INTEGER,way INTEGER,PRIMARY KEY(cell,way)) WITHOUT ROWID")
        createNotes(db)
        createModes(db)
    }
    private fun createModes(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE mode_changes(trip INTEGER REFERENCES trips ON DELETE CASCADE,
            time INTEGER NOT NULL,mono INTEGER NOT NULL,old_mode TEXT,new_mode TEXT,automatic INTEGER)""")
        db.execSQL("CREATE INDEX trip_modes ON mode_changes(trip,mono)")
    }
    private fun createNotes(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE speed_notes(trip INTEGER REFERENCES trips ON DELETE CASCADE,
            time INTEGER NOT NULL,mono INTEGER NOT NULL,kmh REAL,reason TEXT NOT NULL)""")
        db.execSQL("CREATE INDEX trip_notes ON speed_notes(trip,mono)")
    }
    override fun onUpgrade(db: SQLiteDatabase,oldVersion: Int,newVersion: Int) {
        if (oldVersion < 2) createNotes(db)
        if (oldVersion < 3) createModes(db)
    }
    fun switchMode(t: Trip, m: ModeChange): Trip {
        val updated = t.copy(mode=m.to,title="${m.to.title}旅程 · ${stamp.format(Instant.ofEpochMilli(t.start))}",
            duration=maxOf(t.duration,m.mono-t.mono))
        val db = writableDatabase
        db.atomic {
            db.execSQL("INSERT INTO mode_changes VALUES(?,?,?,?,?,?)",
                arrayOf(t.id,m.time,m.mono,m.from.name,m.to.name,if (m.automatic) 1 else 0))
            db.execSQL("UPDATE trips SET mode=?,title=?,duration=? WHERE id=?",
                arrayOf(m.to.name,updated.title,updated.duration,t.id))
        }
        lastWay=null
        return updated
    }
    private fun modes(t: Trip) = readableDatabase.rawQuery(
        "SELECT time,mono,old_mode,new_mode,automatic FROM mode_changes WHERE trip=? ORDER BY mono,rowid",arrayOf(t.id.toString())
    ).rows { ModeChange(it.getLong(0),it.getLong(1),Mode.valueOf(it.getString(2)),Mode.valueOf(it.getString(3)),it.getInt(4)==1) }
    fun note(t: Trip,n: SpeedNote) {
        val db=writableDatabase
        db.atomic {
            db.execSQL("INSERT INTO speed_notes VALUES(?,?,?,?,?)",arrayOf(t.id,n.time,n.mono,n.kmh,n.reason))
            db.execSQL("UPDATE trips SET duration=max(duration,?) WHERE id=?",arrayOf(n.mono-t.mono,t.id))
        }
    }

    private fun notes(t: Trip) = readableDatabase.rawQuery(
        "SELECT time,mono,kmh,reason FROM speed_notes WHERE trip=? ORDER BY mono,rowid",arrayOf(t.id.toString())
    ).rows { SpeedNote(it.getLong(0),it.getLong(1),if (it.isNull(2)) null else it.getDouble(2),it.getString(3)) }

    fun recover() {
        writableDatabase.execSQL("UPDATE trips SET finish=start+duration,interrupted=1 WHERE finish IS NULL")
    }

    fun currentPack(): Pack? = readableDatabase.rawQuery("SELECT * FROM pack",null).rows {
        Pack(it.getString(0),it.getInt(1),Geo(it.getDouble(2),it.getDouble(3)))
    }.firstOrNull()

    fun defaultPack() = context.assets.open("beijing.geojsonl").bufferedReader().use {
        importPack(it,"北京站附近 · OSM 样例")
    }

    fun importPack(reader: BufferedReader,title: String): Pack {
        val db = writableDatabase
        val result = db.atomic {
            db.execSQL("DELETE FROM cells")
            db.execSQL("DELETE FROM ways")
            db.execSQL("DELETE FROM pack")
            var count = 0
            var center: Geo? = null
            var total = 0L
            db.compileStatement("INSERT INTO ways VALUES(?,?)").use { insert ->
                db.compileStatement("INSERT INTO cells VALUES(?,?)").use { link ->
                    fun add(obj: JSONObject) {
                        val way = GeoJson.parse(obj,"local/$count",source(obj)) ?: return
                        if (center == null) center = way.anchor
                        insert.bindLong(1,count.toLong())
                        insert.bindString(2,obj.toString())
                        insert.executeInsert()
                        link.bindLong(2,count.toLong())
                        for (cell in Grid.index(way)) {
                            link.bindLong(1,cell.toLong())
                            link.execute()
                        }
                        count++
                    }
                    // Large packs stream one feature per line. Plain FeatureCollection is for small files.
                    val first = generateSequence { reader.readLine() }.firstOrNull { it.isNotBlank() }
                        ?.removePrefix("\uFEFF") ?: error("文件为空")
                    require(first.length < 6_000_000 && first.trimStart().startsWith("{")) {
                        "请使用 WGS84 GeoJSON 或逐行 GeoJSONL，大文件请先分行裁剪"
                    }
                    total = first.length.toLong()
                    val obj = runCatching { JSONObject(first) }.getOrNull()
                    if (obj?.optString("type") == "Feature") {
                        add(obj)
                        reader.forEachLine { line ->
                            total += line.length
                            require(total <= 160_000_000 && line.length < 1_500_000) { "文件过大，请按旅程裁剪" }
                            if (line.isNotBlank()) add(JSONObject(line))
                        }
                    } else {
                        require(first.length < 6_000_000) { "大文件请用 GeoJSONL" }
                        val collection = obj ?: JSONObject(buildString {
                            append(first)
                            reader.forEachLine {
                                require(length + it.length < 6_000_000) { "大文件请用 GeoJSONL" }
                                append('\n').append(it)
                            }
                        })
                        require(collection.optString("type") == "FeatureCollection" && !collection.has("crs")) {
                            "需要 WGS84 GeoJSON FeatureCollection 或 GeoJSONL"
                        }
                        val fs = collection.getJSONArray("features")
                        for (i in 0 until fs.length()) add(fs.getJSONObject(i))
                    }
                }
            }
            val p = center ?: error("未找到支持的线路或地点")
            db.execSQL("INSERT INTO pack VALUES(?,?,?,?)",arrayOf(title,count,p.lat,p.lon))
            Pack(title,count,p)
        }
        cache.evictAll()
        return result
    }
    private fun source(obj: JSONObject) = obj.getJSONObject("properties").optString("tm:source","用户导入").take(120)

    fun near(p: Geo, radius: Double = 1300.0): List<Way> {
        val cells = Grid.around(p,radius)
        val local=lookup(readableDatabase,cells)
        val original=if (p.lat in 21.9..40.5 && p.lon in 111.0..119.0) lookup(rail,cells) else emptyList()
        val western=if (p.lat in 22.8..45.4 && p.lon in 82.4..117.5) lookup(west,cells) else emptyList()
        val east=p.lat in 21.0..48.0 && p.lon in 105.0..132.0
        val base=if (east) lookup(capital,cells) else emptyList()
        if (p.lat !in 17.5..54.0 || p.lon !in 73.0..136.0) return local
        return (base+western+lookup(national,cells,true)+local+original)
            .filterNot { it.id in pending || (east && it.id in excluded) }.distinctBy { it.id }
            .map { way -> shared[way.id]?.let { way.copy(lines=way.lines+it) } ?: way }
    }
    private fun lookup(db: SQLiteDatabase,cells: List<Int>,packed:Boolean=false): List<Way> {
        val ids = db.rawQuery("SELECT DISTINCT way FROM cells WHERE cell IN (${cells.joinToString()})",null)
            .rows { it.getLong(0) }
        val missing = ids.filter { cache.get(it) == null }
        val ways = ids.mapNotNull { cache.get(it) }.toMutableList()
        missing.chunked(400).forEach { chunk ->
            val columns=if(packed) "id,data,ref,xy" else "id,data"
            db.rawQuery("SELECT $columns FROM ways WHERE id IN (${chunk.joinToString()})",null).use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val obj = JSONObject(c.getString(1))
                    val way = if (!packed) GeoJson.parse(obj,"local/$id",source(obj)) else {
                        val input=java.nio.ByteBuffer.wrap(c.getBlob(3))
                        val pts=List(input.remaining()/8) {
                            val lon=input.int/1e7
                            Geo(input.int/1e7,lon)
                        }
                        val node=pts.size==1
                        val ref=(if(node) "node/" else "way/")+c.getLong(2)
                        val feature=JSONObject().put("type","Feature").put("properties",obj)
                            .put("geometry",JSONObject().put("type",if(node) "Point" else "LineString"))
                        GeoJson.parse(feature,ref,nationalSource,pts)
                    } ?: continue
                    cache.put(id,way)
                    ways.add(way)
                }
            }
        }
        return ways
    }

    private var lastWay: String? = null
    private var segmentSeq = 0
    fun create(mode: Mode, now: Long, mono: Long): Trip {
        val title = "${mode.title}旅程 · ${stamp.format(Instant.ofEpochMilli(now))}"
        val db = writableDatabase
        db.execSQL("INSERT INTO trips(title,mode,start,mono,duration,stats) VALUES(?,?,?,?,0,?)",
            arrayOf(title,mode.name,now,mono,Codec.encode(Stats())))
        val id = db.rawQuery("SELECT last_insert_rowid()",null).use { it.moveToFirst(); it.getLong(0) }
        lastWay = null
        return Trip(id,title,mode,now,mono)
    }

    fun append(t: Trip, frame: Frame) {
        val db = writableDatabase
        val s = frame.sample
        val seq = t.stats.count
        val time = s.reading.raw.time
        db.atomic {
            db.execSQL("INSERT INTO fixes VALUES(?,?,?,?)",arrayOf(t.id,seq,Codec.encode(s), if (s.reading.breakBefore) 1 else 0))
            db.execSQL("UPDATE trips SET duration=?, stats=? WHERE id=?",arrayOf(t.duration,Codec.encode(t.stats),t.id))
            frame.encounter.changed.forEach { p ->
                db.execSQL("INSERT OR REPLACE INTO passages VALUES(?,?,?,?)",arrayOf(t.id,p.wayId,p.enter,Codec.encode(p)))
            }
            if (s.routeId != null) {
                if (lastWay == s.routeId && !s.reading.breakBefore) {
                    db.execSQL("UPDATE segments SET lastSeen=? WHERE trip=? AND seq=?",arrayOf(time,t.id,segmentSeq))
                } else {
                    segmentSeq = seq
                    db.execSQL("INSERT INTO segments VALUES(?,?,?,?,?,?,?)",
                        arrayOf(t.id,seq,s.routeId,s.route,s.category,time,time))
                }
            }
            lastWay = s.routeId
        }
    }

    fun finish(t: Trip) = writableDatabase.execSQL(
        "UPDATE trips SET finish=?,duration=? WHERE id=?",arrayOf(t.end,t.duration,t.id))
    fun history() = readableDatabase.rawQuery("SELECT * FROM trips WHERE finish IS NOT NULL ORDER BY id DESC",null).rows {
        Trip(it.getLong(0),it.getString(1),Mode.valueOf(it.getString(2)),it.getLong(3),
            it.getLong(4),it.getLong(5),it.getLong(6),Codec.stats(it.getString(7)),it.getInt(8)==1)
    }
    fun remove(id: Long) = writableDatabase.delete("trips","finish IS NOT NULL AND id=?", arrayOf(id.toString()))

    fun samples(t: Trip): List<Sample> {
        val db = readableDatabase
        val args = arrayOf(t.id.toString())
        // All raw samples stay on disk. Keep both sides of breaks separate in the display track.
        val step = (t.stats.count/3500+1)
        return db.rawQuery("""SELECT data FROM fixes WHERE trip=? AND
            (seq % $step=0 OR seq=1 OR seq=${t.stats.count} OR split=1) ORDER BY seq""",args)
            .rows { Codec.sample(it.getString(0)) }
    }
    fun detail(t: Trip): Detail {
        val db = readableDatabase
        val args = arrayOf(t.id.toString())
        val events = db.rawQuery("SELECT data FROM passages WHERE trip=? ORDER BY entered",args)
            .rows { Codec.passage(it.getString(0)) }
        val sections = db.rawQuery("SELECT way,route,kind,entered,lastSeen FROM segments WHERE trip=? ORDER BY seq",args)
            .rows { Segment(it.getString(0),it.getString(1),it.getString(2),it.getLong(3),it.getLong(4)) }
        return Detail(samples(t),events,sections,notes(t),modes(t))
    }
    fun export(t: Trip, csv: Boolean, writer: Writer) {
        readableDatabase.rawQuery("SELECT data FROM fixes WHERE trip=? ORDER BY seq",arrayOf(t.id.toString())).use { c ->
            val rows = sequence { while (c.moveToNext()) yield(Codec.sample(c.getString(0))) }
            if (csv) Export.csv(writer,rows,notes(t),modes(t)) else Export.gpx(writer,t.title,rows)
        }
    }
}
