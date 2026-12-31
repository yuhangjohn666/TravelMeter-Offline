package cn.travelmeter.core

import org.json.JSONObject
import kotlin.math.*

enum class Structure { BRIDGE, TUNNEL }

data class Way(
    val id: String, val points: List<Geo>, val mode: Mode?, val category: String,
    val name: String?, val structure: Structure? = null, val structureName: String? = null,
    val kind: String? = null, val lengthM: Double? = null, val source: String = "用户导入",
    val lines: Set<String> = emptySet(), val services: Set<String> = emptySet(),
    val endpoints: Pair<Long,Long>? = null
) {
    val route get() = name ?: "线路名称暂无数据"
    // This describes the track, not the passenger's train number or service.
    val routeLabel get() = if (services.isEmpty()) name else
        "${name ?: "轨道"} · 可经由 ${services.joinToString(" / ")}"
    val title get() = (if (structure != null) structureName else name) ?: "名称暂无数据"
    val label get() = kind ?: category
    val anchor get() = points[points.size / 2]
    val group get() = name?.let { "$mode/$it" } ?: id
}

object GeoJson {
    private val roads = setOf("motorway","trunk","primary","secondary","tertiary","unclassified",
        "residential","living_street","service","road")
    private val rails = setOf("rail","light_rail","subway","narrow_gauge","tram","funicular","monorail","maglev")
    private val length = Regex("""^([0-9]+(?:\.[0-9]+)?)\s*(m|km)?$""", RegexOption.IGNORE_CASE)
    private fun meters(text: String?): Double? {
        val groups = length.matchEntire(text ?: "")?.groupValues ?: return null
        return (groups[1].toDoubleOrNull()?.times(if (groups[2].equals("km", true)) 1000 else 1))
            ?.takeIf { it > 0 && it <= 500_000 }
    }
    fun parse(feature: JSONObject, fallback: String, source: String, packed:List<Geo>?=null): Way? {
        require(feature.getString("type") == "Feature") { "需要 GeoJSON Feature" }
        val props = feature.getJSONObject("properties")
        val tags = props.optJSONObject("tags") ?: props
        fun tag(key: String) = tags.optString(key, "").trim().takeIf { it.isNotEmpty() && it != "null" }?.take(160)
        fun yes(key: String) = tag(key)?.let { it !in setOf("no","false","0") } == true
        val id = feature.optString("id","").ifBlank { props.optString("@id","").ifBlank { fallback } }.take(100)
        val geom = feature.getJSONObject("geometry")
        val coordinates = if (packed==null) geom.getJSONArray("coordinates") else null
        fun point(a: org.json.JSONArray) = Geo(a.getDouble(1), a.getDouble(0)).also {
            require(it.valid) { "经纬度越界" }
        }
        val name = tag("name:zh") ?: tag("name")
        if (geom.getString("type") == "Point") {
            val category = when {
                tag("railway") in setOf("station","halt") -> "铁路车站"
                tag("aeroway") == "aerodrome" -> "机场"
                tag("highway") == "services" -> "服务区"
                tag("place") != null -> "地名"
                tag("natural") == "peak" -> "山峰"
                else -> return null
            }
            return Way(id, packed ?: listOf(point(requireNotNull(coordinates))), null, category, name, source = source)
        }
        if (geom.getString("type") != "LineString") return null
        val rail = tag("railway")
        if (rail != null && listOf("abandoned","disused","demolished","razed","removed","proposed","construction","dismantled").any { yes(it) }) return null
        val road = tag("highway")?.removeSuffix("_link")
        val mode = when {
            rail in rails -> Mode.TRAIN
            road in roads -> Mode.CAR
            else -> return null
        }
        val count=packed?.size ?: requireNotNull(coordinates).length()
        require(count in 2..30000) { "单条线路的点数应为 2–30000" }
        val points = packed ?: List(count) { point(requireNotNull(coordinates).getJSONArray(it)) }
        val ref = tag("ref")
        val category = if (mode == Mode.TRAIN) tag("tm:category") ?: when {
            tag("highspeed") == "yes" -> "高速铁路"
            rail == "subway" -> "地铁"
            rail == "light_rail" -> "轻轨"
            rail == "tram" -> "有轨电车"
            tag("highspeed") == "no" -> "普速铁路"
            else -> "铁路"
        } else when {
            road == "motorway" -> "高速公路"
            ref?.matches(Regex("G[0-9]{3}")) == true -> "国道"
            ref?.matches(Regex("S[0-9]{3}")) == true -> "省道"
            road in setOf("residential","living_street") -> "居住区道路"
            road == "trunk" -> "干线公路"
            else -> "道路"
        }
        val structure = when {
            yes("bridge") -> Structure.BRIDGE
            yes("tunnel") -> Structure.TUNNEL
            else -> null
        }
        val prefix = if (mode == Mode.TRAIN) "铁路" else "公路"
        val facilityName = when (structure) {
            Structure.BRIDGE -> tag("bridge:name:zh") ?: tag("bridge:name") ?: tag("name:bridge")
            Structure.TUNNEL -> tag("tunnel:name:zh") ?: tag("tunnel:name") ?: tag("name:tunnel")
            else -> null
        }
        val kind = when (structure) {
            Structure.TUNNEL -> prefix + "隧道"
            Structure.BRIDGE -> when {
                tag("bridge") == "viaduct" -> prefix + "高架桥"
                facilityName?.contains("特大桥") == true -> prefix + "特大桥"
                tag("bridge:crossing") in setOf("river","waterway") -> prefix + "跨河桥"
                else -> prefix + "桥梁"
            }
            null -> null
        }
        val lengthKey = when (structure) {
            Structure.BRIDGE -> "bridge:length"
            Structure.TUNNEL -> "tunnel:length"
            null -> null
        }
        fun labels(key: String) = tag(key)?.split('|')?.filter { it.isNotBlank() }?.toSet().orEmpty()
        val ends=tag("tm:nodes")?.split('|')?.mapNotNull { it.toLongOrNull() }
        return Way(id, points, mode, category, name ?: ref, structure, facilityName, kind,
            lengthKey?.let { meters(tag(it) ?: tag("length")) }, source,
            labels("tm:lines"),labels("tm:services"),
            if (ends?.size==2) ends[0] to ends[1] else null)
    }
}

/** Short-range tangent plane for one GNSS fix. Distances along an OSM way are never reported
 * as the length of a named structure, which may span multiple ways. */
data class Projection(val way: Way, val point: Geo, val distance: Double, val heading: Double,
                      val along: Double, val total: Double)

fun project(pos: Geo, way: Way): Projection {
    val factor = 111195.08
    val scale = factor * cos(Math.toRadians(pos.lat)).coerceAtLeast(1e-6)
    if (way.points.size == 1) return Projection(way,way.anchor,pos.distance(way.anchor),0.0,0.0,0.0)
    var best = Double.POSITIVE_INFINITY
    var along = 0.0
    var heading = 0.0
    var total = 0.0
    var foot = way.points.first()
    for (i in 1..way.points.lastIndex) {
        val a = way.points[i-1]
        val b = way.points[i]
        val x = (a.lon - pos.lon) * scale
        val y = (a.lat - pos.lat) * factor
        val dx = (b.lon - a.lon) * scale
        val dy = (b.lat - a.lat) * factor
        val len = hypot(dx,dy)
        if (len < 0.01) continue
        val t = (-(x*dx+y*dy)/(len*len)).coerceIn(0.0,1.0)
        val d = hypot(x+t*dx, y+t*dy)
        if (d < best) {
            best = d
            foot = Geo(a.lat + t*(b.lat-a.lat),a.lon + t*(b.lon-a.lon))
            along = total + t*len
            heading = (Math.toDegrees(atan2(dx,dy))+360)%360
        }
        total += len
    }
    return Projection(way,foot,best,heading,along,total)
}

object Grid {
    // 0.01° cells, packed into positive integer keys. Import bounds limit pathological inputs.
    private fun x(lon: Double) = floor((lon+180)*100).toInt()
    private fun y(lat: Double) = floor((lat+90)*100).toInt()
    private fun cells(a: Geo, b: Geo, max: Int): List<Int> {
        val xs = x(min(a.lon,b.lon))..x(max(a.lon,b.lon))
        val ys = y(min(a.lat,b.lat))..y(max(a.lat,b.lat))
        require(xs.count().toLong()*ys.count() <= max) { "线路跨度过大，请先分段裁剪" }
        return xs.flatMap { x -> ys.map { y -> y*40000+x } }
    }
    fun index(w: Way): Set<Int> {
        if (w.points.size == 1) return setOf(y(w.anchor.lat)*40000+x(w.anchor.lon))
        val keys = mutableSetOf<Int>()
        for (i in 1..w.points.lastIndex) {
            keys.addAll(cells(w.points[i-1], w.points[i], 2048))
            require(keys.size <= 4096) { "请先分段裁剪" }
        }
        return keys
    }
    fun around(p: Geo, radius: Double): List<Int> {
        val dy = radius / 110000.0
        val dx = dy / cos(Math.toRadians(p.lat)).coerceAtLeast(0.08)
        return cells(Geo(p.lat-dy,p.lon-dx),Geo(p.lat+dy,p.lon+dx),2048)
    }
}
