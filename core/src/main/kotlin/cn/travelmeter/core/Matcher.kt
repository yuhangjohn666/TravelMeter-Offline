package cn.travelmeter.core

import kotlin.math.*

data class Match(val projection: Projection, val confidence: Int, val facilityCertain: Boolean) {
    val way get() = projection.way
}

private fun angle(a: Double, b: Double) = abs((a - b + 540) % 360 - 180)
private fun axis(a: Double, b: Double) = min(angle(a,b),angle(a,(b+180)%360))
private fun connected(a: Way, b: Way): Boolean {
    val u=a.endpoints
    val v=b.endpoints
    if (u!=null && v!=null)
        return u.first==v.first || u.first==v.second || u.second==v.first || u.second==v.second
    return listOf(a.points.first(),a.points.last()).any { p ->
        p.distance(b.points.first()) < 4 || p.distance(b.points.last()) < 4
    }
}

/** Online Viterbi-style beam over ways. Scores are relative log weights, not calibrated probabilities. */
class Matcher(private val mode: Mode) {
    private data class State(val proj: Projection, val score: Double)
    private var beam = emptyList<State>()
    private var frames = 0

    fun update(r: Reading, candidates: List<Projection>): Match? {
        if (r.breakBefore || !r.accepted) { beam = emptyList(); frames = 0 }
        if (!r.accepted || mode == Mode.PLANE) return null
        val acc = (r.raw.accuracy ?: 100.0).coerceAtLeast(5.0)
        val sigma = max(6.0, acc * 0.85)
        val considered = candidates.filter {
            it.way.mode == mode && it.total > 0 && it.distance <= min(95.0, max(28.0, acc * 2.8))
        }.sortedBy { it.distance }.take(36)
        val states = considered.map { q ->
            val d = r.heading?.let { axis(it,q.heading) } ?: 0.0
            val angleSigma = when {
                (r.speed ?: 0.0) >= 12 -> 19.0
                (r.speed ?: 0.0) >= 4 -> 30.0
                else -> 60.0
            }
            val speedCost = if ((r.speed ?: 0.0) > 32 &&
                q.way.category in setOf("居住区道路","有轨电车")) 2.2 else 0.0
            val emission = -0.5*(q.distance/sigma).pow(2) - 0.5*(d/angleSigma).pow(2) - speedCost
            val path = beam.maxOfOrNull { s ->
                val a = s.proj
                val same = a.way.id == q.way.id
                val travel = if (same) abs(a.along - q.along) else a.point.distance(q.point)
                val switch = when {
                    same -> 0.0
                    connected(a.way,q.way) -> 0.18
                    a.way.group == q.way.group -> 0.75
                    else -> 2.1
                }
                s.score * 0.84 - switch - abs(travel - r.distance) / (sigma + 0.24*r.distance)
            } ?: 0.0
            State(q, emission + path)
        }.sortedByDescending { it.score }.take(12)
        val best = states.firstOrNull()
        if (best == null) { frames = 0; beam = emptyList(); return null }
        beam = states.map { it.copy(score = it.score - best.score) }
        frames++
        val q = best.proj
        // Multiple service memberships of one physical way are not rival tracks.
        // Repeated fixes with a constant GNSS offset cannot resolve a close parallel pair.
        if (mode==Mode.TRAIN && considered.any {
            it.way.group!=q.way.group && axis(it.heading,q.heading)<10 &&
            abs(it.distance-q.distance)<acc*0.60 && it.along>0.1 && it.total-it.along>0.1 &&
            q.along>0.1 && q.total-q.along>0.1
        }) return null
        val rival = states.firstOrNull { it.proj.way.group != q.way.group }
        val margin = rival?.let { best.score-it.score } ?: 5.0
        val headingError = r.heading?.let { axis(it,q.heading) } ?: 0.0
        val certainty = (100 * (1 - exp(-margin)) *
            exp(-0.20*(q.distance/sigma).pow(2) -0.35*(headingError/45).pow(2)) *
            min(1.0, 15/acc) * min(1.0, 0.60 + frames * 0.12)).roundToInt().coerceIn(0,99)
        if (frames < 2 || certainty < 55 || acc > 28 || headingError > 60 || q.distance > 28) return null
        val conflict = beam.drop(1).any {
            val w = it.proj.way
            it.score > -0.65 && (w.structure != q.way.structure || w.structureName != q.way.structureName)
        }
        val inside = q.along > 0.01 && q.along < q.total - 0.01
        return Match(q, certainty, !conflict && inside && q.distance <= min(20.0, max(acc * 1.2, 9.0)))
    }
}

data class Passage(
    val wayId: String, val name: String?, val type: String, val route: String?, val length: Double?,
    val source: String, val confidence: Int, val tunnel: Boolean, val enter: Long?, val leave: Long? = null
) {
    companion object {
        fun of(w: Way, confidence: Int, time: Long?) = Passage(w.id,w.structureName,w.label,w.name,
            w.lengthM,w.source,confidence,w.structure == Structure.TUNNEL,time)
    }
    val status get() = when {
        enter == null -> "即将经过"
        leave == null -> "正在经过"
        else -> "已经通过"
    }
}

data class Encounter(val current: Passage? = null, val changed: List<Passage> = emptyList())

class Facilities {
    private var active: Passage? = null
    private var misses = 0
    private var firstOutside: Long? = null
    private var previous: Passage? = null

    fun update(r: Reading, match: Match?, nearby: List<Projection>): Encounter {
        if (match == null) return Encounter()
        val now = r.raw.time
        val w = match.way
        val hit = w.structure != null && match.facilityCertain
        val old = active
        val changes = mutableListOf<Passage>()
        if (old != null && hit && old.wayId == w.id) {
            misses = 0
            firstOutside = null
            return Encounter(old)
        }
        if (old != null) {
            if (w.id == old.wayId) return Encounter()
            if (misses++ == 0) firstOutside = now
            if (misses < 2 && !hit) return Encounter()
            previous = old.copy(leave = firstOutside).also { changes += it }
            active = null
            misses = 0
            firstOutside = null
        }
        if (hit) {
            active = Passage.of(w, match.confidence, now).also { changes += it }
            return Encounter(active,changes)
        }
        val heading = r.heading
        if (heading != null && (r.speed ?: 0.0) > 2) {
            val ahead = nearby.filter { p ->
                p.way.structure != null && p.way.mode == w.mode && p.way.id != w.id &&
                    p.distance in 5.0..min(450.0,max(70.0,r.speed!!*9)) &&
                    (w.group == p.way.group || connected(w,p.way)) &&
                    angle(heading,r.raw.pos.bearing(p.point)) < 19 && axis(heading,p.heading) < 30 &&
                    (p.along < 1 || p.total - p.along < 1)
            }.sortedBy { it.distance }
            val next = ahead.firstOrNull()
            if (next != null && ahead.drop(1).none { it.distance-next.distance < 12 &&
                    (it.way.structureName != next.way.structureName || it.way.structure != next.way.structure) }) {
                return Encounter(Passage.of(next.way,min(75,match.confidence),null),changes)
            }
        }
        return Encounter(previous?.takeIf { now - (it.leave ?: now) in 0..15000 },changes)
    }
}
