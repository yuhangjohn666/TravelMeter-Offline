package cn.travelmeter

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cn.travelmeter.core.Mode
import kotlin.math.roundToInt

@Composable
fun ModeSelector(mode: Mode, select: (Mode) -> Unit, compact: Boolean = false) {
    val clock = remember { Animatable(1f) }
    var motion by remember { mutableStateOf(ModeMotion(ModePose(mode), mode)) }
    val pose by remember { derivedStateOf { motion.at(clock.value) } }
    val highlighted by remember { derivedStateOf { pose.position.roundToInt() } }
    LaunchedEffect(mode) {
        if (mode == motion.target) return@LaunchedEffect
        val next = ModeMotion(pose, mode)
        clock.snapTo(0f)
        motion = next
        clock.animateTo(1f, tween(next.durationMs, easing = LinearEasing))
    }

    val track = remember {
        Brush.linearGradient(listOf(Color(0xE6D8ECFB), Color(0xEFE1EEF9), Color(0xE6CCE2F4)))
    }
    Box(Modifier.widthIn(max = if (compact) 224.dp else 250.dp).fillMaxWidth().height(if (compact) 34.dp else 38.dp)
        .background(track, CircleShape).border(1.dp,Color.White.copy(.78f),CircleShape).padding(3.dp)) {
        // Only the paint and label layers read every frame. Touch targets stay in place.
        Canvas(Modifier.matchParentSize()) { drawVehicleSurface(pose, compact) }
        Row(Modifier.fillMaxSize().selectableGroup()) {
            for (item in Mode.entries) {
                val active = highlighted == item.ordinal
                Row(
                    Modifier.weight(1f).fillMaxHeight().selectable(
                        selected = mode == item,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null, role = Role.Tab
                    ) { select(item) }.graphicsLayer {
                        alpha = pose.labelAlpha(item.ordinal)
                        scaleX = .94f + .06f * alpha
                        scaleY = scaleX
                    },
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Mark(item.glyph(), if (active) Accent else Dim, if (compact) 15 else 17)
                    Spacer(Modifier.width(4.dp))
                    Txt(item.title, if (compact) 11 else 12, if (active) TextColor else Dim,
                        if (active) FontWeight.SemiBold else FontWeight.Medium, lines = 1)
                }
            }
        }
    }
}
