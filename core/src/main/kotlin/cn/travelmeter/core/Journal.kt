package cn.travelmeter.core

import java.io.Writer
import java.time.Instant

data class Sample(
    val reading: Reading, val routeId: String? = null, val route: String? = null,
    val category: String? = null, val confidence: Int? = null,
    val facilityId: String? = null, val facility: String? = null, val status: String? = null,
    val source: String? = null, val facilityType: String? = null, val lengthM: Double? = null
)

data class Frame(val sample: Sample, val encounter: Encounter, val nearby: List<Projection>)

class Journey(mode: Mode, startMono: Long) {
    var mode = mode
        private set
    private val telemetry = Telemetry(mode, startMono)
    private var matcher = Matcher(mode)
    private var facilities = Facilities()
    fun select(next: Mode) {
        mode = next
        telemetry.mode = next
        matcher = Matcher(next)
        facilities = Facilities()
    }
    var stats = Stats()
        private set
    fun interrupt() = telemetry.interrupt()
    fun record(fix: Fix, query: (Geo) -> List<Way>): Frame = record(telemetry.process(fix),query)
    fun record(r: Reading, query: (Geo) -> List<Way>): Frame {
        val fix = r.raw
        stats = stats.add(r)
        val local = if (r.accepted) query(fix.pos).map { project(fix.pos, it) }
            .filter { it.distance < 1300 }.sortedBy { it.distance } else emptyList()
        val m = matcher.update(r, local)
        val event = facilities.update(r,m,local)
        val a = event.current
        return Frame(Sample(r,m?.way?.id,m?.way?.routeLabel,m?.way?.category,m?.confidence,
            a?.wayId,a?.name,a?.status,m?.way?.source ?: a?.source,a?.type,a?.length), event, local)
    }
}

/** One-pass export. CSV contains every received fix, including rejected observations. */
object Export {
    private fun text(v: Any?): String {
        if (v == null) return ""
        if (v !is String) return v.toString()
        val safe = if (v.trimStart().firstOrNull() in listOf('=','+','-','@')) "'$v" else v
        return "\"" + safe.replace("\"","\"\"") + "\""
    }
    private fun xml(s: String) = s.filter { it >= ' ' }.replace("&","&amp;")
        .replace("<","&lt;").replace(">","&gt;")
    fun csv(out: Writer, rows: Sequence<Sample>, notes: List<SpeedNote> = emptyList(),
            modes: List<ModeChange> = emptyList()) {
        out.write("\uFEFFtime_utc,elapsed_realtime_ms,lat_wgs84,lon_wgs84,h_acc_m,raw_mps,speed_acc_mps,bearing_deg,raw_ellipsoid_m,v_acc_m,pressure_hpa,mock,accepted,break_before,validated_mps,display_kmh,validated_ellipsoid_m,step_m,flags,way_id,route,category,confidence,facility_id,facility,status,facility_type,tagged_length_m,source,licence_url,acceleration_mps2,record_type,manual_kmh\r\n")
        var index = 0
        var change = 0
        fun writeNotes(until: Long) {
            while (true) {
                val m = modes.getOrNull(change)
                val n = notes.getOrNull(index)
                if (m == null && n == null) break
                val isMode = m != null && (n == null || m.mono <= n.mono)
                val mono = if (isMode) m!!.mono else n!!.mono
                if (mono > until) break
                val fields = MutableList<Any?>(33) { null }
                fields[0] = Instant.ofEpochMilli(if (isMode) m!!.time else n!!.time)
                fields[1] = mono
                if (isMode) {
                    fields[18] = m!!.description
                    fields[31] = "mode"
                    change++
                } else {
                    fields[18] = n!!.reason
                    fields[31] = if (n.kmh == null) "resume" else "manual"
                    fields[32] = n.kmh
                    index++
                }
                out.write(fields.joinToString(",") { text(it) } + "\r\n")
            }
        }
        for (s in rows) {
            val r = s.reading
            val f = r.raw
            writeNotes(f.mono)
            out.write(listOf(Instant.ofEpochMilli(f.time), f.mono, f.pos.lat, f.pos.lon, f.accuracy,
                f.speed, f.speedAccuracy, f.bearing, f.altitude, f.verticalAccuracy, f.pressure, f.mock,
                r.accepted,r.breakBefore,r.speed,r.display?.times(3.6),r.height,r.distance,r.flags.joinToString("|"),
                s.routeId,s.route,s.category,s.confidence,s.facilityId,s.facility,s.status,s.facilityType,s.lengthM,
                s.source,if (s.source?.contains("OpenStreetMap")==true) "https://www.openstreetmap.org/copyright" else null,
                r.acceleration,f.origin.name.lowercase(),null
            ).joinToString(",") { text(it) })
            out.write("\r\n")
        }
        writeNotes(Long.MAX_VALUE)
    }

    fun gpx(out: Writer, title: String, rows: Sequence<Sample>) {
        out.write("""<?xml version="1.0" encoding="UTF-8"?>
<gpx version="1.1" creator="TravelMeter" xmlns="http://www.topografix.com/GPX/1/1" xmlns:tm="urn:travelmeter:1">
<trk><name>${xml(title)}</name><desc>WGS84 GNSS 椭球高，速度单位 m/s</desc>
""")
        var open = false
        for ((r) in rows) {
            if (!r.accepted || r.breakBefore) {
                if (open) out.write("</trkseg>\n")
                open = false
            }
            if (!r.accepted) continue
            if (!open) { out.write("<trkseg>\n"); open = true }
            val f = r.raw
            out.write("""<trkpt lat="${f.pos.lat}" lon="${f.pos.lon}">""")
            r.height?.let { out.write("<ele>$it</ele>") }
            out.write("<time>${Instant.ofEpochMilli(f.time)}</time><extensions>")
            out.write("<tm:provider>${f.origin.name.lowercase()}</tm:provider>")
            f.speed?.takeIf { it.isFinite() }?.let { out.write("<tm:rawMps>$it</tm:rawMps>") }
            r.display?.let { out.write("<tm:displayMps>$it</tm:displayMps>") }
            out.write("</extensions></trkpt>\n")
        }
        if (open) out.write("</trkseg>\n")
        out.write("</trk></gpx>\n")
    }
}
