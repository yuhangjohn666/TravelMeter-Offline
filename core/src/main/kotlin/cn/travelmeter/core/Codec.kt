package cn.travelmeter.core

import org.json.JSONArray

/** Append-only sample fields. Pre-0.4 rows were always from GNSS. */
object Codec {
    private fun json(vararg values: Any?): String {
        val a = JSONArray()
        values.forEach { a.put(if (it is Double && !it.isFinite()) it.toString() else it ?: org.json.JSONObject.NULL) }
        return a.toString()
    }
    private fun JSONArray.d(i: Int) = if (isNull(i)) null else getStringOrNumber(i).toDouble()
    private fun JSONArray.getStringOrNumber(i: Int) = get(i).toString()
    private fun JSONArray.s(i: Int) = if (isNull(i)) null else getString(i)
    private fun JSONArray.l(i: Int) = if (isNull(i)) null else getLong(i)
    fun encode(s: Sample): String {
        val r = s.reading
        val f = r.raw
        return json(f.time, f.mono, f.pos.lat, f.pos.lon, f.accuracy, f.speed, f.speedAccuracy,
            f.bearing, f.altitude, f.verticalAccuracy, f.pressure, f.mock, r.accepted, r.breakBefore,
            r.speed, r.display, r.height, r.distance, r.flags.joinToString("|"), r.heading,
            s.routeId,s.route,s.category,s.confidence,s.facilityId,s.facility,s.status,s.source,s.facilityType,s.lengthM,
            r.acceleration,f.origin.name)
    }
    fun sample(data: String) = with(JSONArray(data)) {
        val f = Fix(getLong(0),getLong(1),Geo(d(2)!!,d(3)!!),d(4),d(5),d(6),d(7),d(8),d(9),d(10),getBoolean(11),
            s(31)?.let(Origin::valueOf) ?: Origin.GNSS)
        val r = Reading(f,getBoolean(12),getBoolean(13),d(14),d(15),d(16),getDouble(17),
            getString(18).split('|').filter { it.isNotEmpty() },d(19),d(30))
        Sample(r,s(20),s(21),s(22),l(23)?.toInt(),s(24),s(25),s(26),s(27),s(28),d(29))
    }
    fun encode(p: Passage) = json(p.wayId,p.name,p.type,p.route,p.length,p.source,
        p.confidence,p.tunnel,p.enter,p.leave)
    fun passage(data: String) = with(JSONArray(data)) {
        Passage(getString(0),s(1),getString(2),s(3),d(4),getString(5),getInt(6),getBoolean(7),l(8),l(9))
    }
    fun encode(s: Stats) = json(s.meters,s.peak,s.high,s.low,s.count,s.valid,s.flagged)
    fun stats(data: String) = with(JSONArray(data)) {
        Stats(getDouble(0),d(1),d(2),d(3),getInt(4),getInt(5),getInt(6))
    }
}
