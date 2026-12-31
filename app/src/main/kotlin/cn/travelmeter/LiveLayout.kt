package cn.travelmeter

/** All dimensions in dp relative to the safe drawing area, except the centered x axis.
 * Use the same geometry for the camera, label exclusions and both map backends. */
internal class LiveLayout(val width: Float, val height: Float) {
    val wide = width > height
    val compact = wide || height < 460f
    val topGap = if (compact) 3f else 6f
    val modes = if (compact) 34f else 38f
    // Leave a full marker diameter between the last readout and the toolbar on short phones.
    val speed = if (compact) minOf(43f+(height-210f)*.26f,(height-222f)/1.1f).coerceIn(38f,83f)
        else (height * .136f).coerceIn(66f,100f)
    val speedHeight = speed * 1.10f
    val metrics = if (compact) 20f else 23f
    val source = if (compact) 34f else 38f
    val readout = topGap + modes + speedHeight + metrics + source
    val dockWidth = minOf(if (compact) minOf(286f,(width-176f).coerceAtLeast(246f)) else 306f, (width - 16f).coerceAtLeast(1f))
    val dockHeight = if (compact) 44f else 48f
    val dockInset = if (wide && width >= 425f) 12f else (width - dockWidth)/2f
    val sideInfo = wide && width>=425f
    val infoRoom = if (sideInfo) width-dockWidth-dockInset-26f else width-24f
    // The last strip belongs only to the native map mark and attribution.
    val dockBottom = 38f
    val dockTop = height - dockBottom - dockHeight
    val fadeEnd = minOf(height - 46f, readout + if (compact) 32f else 72f).coerceAtLeast(1f)
    val pinY = maxOf(readout + 28f, height * (if (wide) .65f else .58f))
        .coerceAtMost(if (wide && width > 735f) height - 47f else dockTop - 25f)
        .coerceAtLeast(height * .45f)
}
