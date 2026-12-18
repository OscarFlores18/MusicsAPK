package app.lento.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.foundation.clickable
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lento.EQ_PRESETS
import app.lento.Effects
import app.lento.MAX_SEMITONES
import app.lento.PRESETS
import app.lento.PlayerViewModel
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Barra que se llena desde [origin] hasta [value], los dos entre 0 y 1.
 * Se engancha al pasar cerca del origen, para volver fácil al valor neutro.
 */
@Composable
private fun OriginSlider(
    label: String,
    text: String,
    value: Float,
    accent: Color,
    onValue: (Float) -> Unit,
    modifier: Modifier = Modifier,
    origin: Float = 0.5f,
    vertical: Boolean = false,
) {
    val currentOnValue by rememberUpdatedState(onValue)
    var dragging by remember { mutableStateOf(false) }
    val thumb by animateFloatAsState(if (dragging) 12f else 9f, label = "punto")
    Canvas(
        modifier
            .semantics {
                contentDescription = label
                stateDescription = text
                progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f)
                setProgress { onValue(it.coerceIn(0f, 1f)); true }
            }
            .pointerInput(vertical, origin) {
                val margin = 12.dp.toPx()
                fun report(p: Offset) {
                    val f = if (vertical) 1 - (p.y - margin) / (size.height - margin * 2)
                    else (p.x - margin) / (size.width - margin * 2)
                    currentOnValue(if (abs(f - origin) < 0.02f) origin else f.coerceIn(0f, 1f))
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    dragging = true
                    report(down.position)
                    drag(down.id) {
                        it.consume()
                        report(it.position)
                    }
                    dragging = false
                }
            },
    ) {
        val margin = 12.dp.toPx()
        val width = 5.dp.toPx()
        fun at(f: Float) = if (vertical) Offset(center.x, size.height - margin - f * (size.height - margin * 2))
        else Offset(margin + f * (size.width - margin * 2), center.y)
        drawLine(Color.White.copy(alpha = 0.16f), at(0f), at(1f), width, StrokeCap.Round)
        drawLine(accent, at(origin), at(value), width, StrokeCap.Round)
        drawCircle(accent, thumb.dp.toPx(), at(value))
    }
}

@Composable
private fun SmallButton(icon: ImageVector, label: String, tint: Color = Paper, onClick: () -> Unit) {
    IconButton(onClick = onClick) { Icon(icon, label, Modifier.size(22.dp), tint = tint) }
}

/** Velocidad y tono en un solo lugar. Con la cadena puesta, una sola barra mueve los dos. */
@Composable
fun RatePanel(vm: PlayerViewModel, accent: Color, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 8.dp),
    ) {
        Row(Modifier.padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Tasa", Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(
                if (vm.linked) formatPercent(vm.speed) else "Por separado",
                fontSize = if (vm.linked) 20.sp else 14.sp, fontWeight = FontWeight.Bold, color = accent,
            )
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                SmallButton(
                    if (vm.linked) Icons.Rounded.Link else Icons.Rounded.LinkOff,
                    if (vm.linked) "Separar tono y velocidad" else "Unir tono y velocidad",
                    if (vm.linked) accent else Paper.copy(alpha = 0.6f), vm::toggleLinked,
                )
                SmallButton(Icons.Rounded.Refresh, "Volver al original") { vm.applyPreset(PRESETS.first()) }
            }
        }

        val speedSlider = @Composable { name: String ->
            OriginSlider(
                name, formatPercent(vm.speed), (log2(vm.speed) + 1) / 2, accent,
                { vm.changeSpeed(2f.pow(it * 2 - 1)) }, Modifier.fillMaxWidth().height(40.dp),
            )
        }
        if (vm.linked) {
            speedSlider("Tasa")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Stepper("Velocidad", formatPercent(vm.speed), { vm.changeSpeed(vm.speed + it * 0.01f) })
                Stepper("Tono", formatSemitones(vm.semitones), vm::stepSemitones)
            }
        } else {
            Stepper("Velocidad", formatPercent(vm.speed), { vm.changeSpeed(vm.speed + it * 0.01f) }, Modifier.fillMaxWidth())
            speedSlider("Velocidad")
            Stepper("Tono", formatSemitones(vm.semitones), vm::stepSemitones, Modifier.fillMaxWidth())
            OriginSlider(
                "Tono", formatSemitones(vm.semitones), (vm.semitones / MAX_SEMITONES + 1) / 2, accent,
                { vm.changeSemitones((it * 2 - 1) * MAX_SEMITONES) }, Modifier.fillMaxWidth().height(40.dp),
            )
        }

        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) { PRESETS.forEach { p -> Chip(p.name, vm.isActive(p), accent) { vm.applyPreset(p) } } }
    }
}

@Composable
private fun Stepper(label: String, text: String, onStep: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        SmallButton(Icons.Rounded.Remove, "Bajar ${label.lowercase()}") { onStep(-1) }
        Column(Modifier.padding(horizontal = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(text, fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold)
            Text(label, fontSize = 12.sp, lineHeight = 15.sp, color = Paper.copy(alpha = 0.7f))
        }
        SmallButton(Icons.Rounded.Add, "Subir ${label.lowercase()}") { onStep(1) }
    }
}

/** "Sonido HD" arriba de todo y el ecualizador abajo. Va dentro del panel de sonido. */
@Composable
fun EqualizerContent(accent: Color) {
    run {
        Column(Modifier.padding(bottom = 12.dp)) {
            HdCard(accent)
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Ecualizador", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(
                        when {
                            !Effects.enabled -> "Apagado: escuchás el sonido original"
                            Effects.summary == null -> "Prendido, pero plano: subí o bajá alguna barra"
                            else -> "Prendido: ${Effects.summary}"
                        },
                        fontSize = 13.sp, color = if (Effects.summary != null) accent else Muted,
                    )
                }
                Switch(
                    Effects.enabled, Effects::turn,
                    Modifier.semantics { contentDescription = "Activar ecualizador" },
                    colors = SwitchDefaults.colors(checkedTrackColor = accent, checkedThumbColor = Ink),
                )
            }
            EqCurve(accent, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp).height(84.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) { EQ_PRESETS.forEach { p -> Chip(p.name, Effects.isActive(p), accent) { Effects.use(p) } } }

            val color = if (Effects.enabled) accent else Muted
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp)) {
                Effects.bands.forEachIndexed { i, hz ->
                    val db = Effects.levels[i]
                    val name = if (hz >= 1000) "${(hz / 100f).roundToInt() / 10f}k".replace(".0k", "k") else "$hz"
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(formatSemitones(db), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = color, maxLines = 1)
                        OriginSlider(
                            "$name hercios", "${formatSemitones(db)} decibeles", (db / Effects.maxDb + 1) / 2, color,
                            { Effects.setLevel(i, (it * 2 - 1) * Effects.maxDb) },
                            Modifier.fillMaxWidth().height(170.dp), vertical = true,
                        )
                        Text(name, fontSize = 12.sp, color = Muted, maxLines = 1)
                    }
                }
            }
            Row(Modifier.padding(start = 20.dp, end = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Refuerzo\nde graves", fontSize = 14.sp, lineHeight = 18.sp)
                val percent = "${(Effects.bass * 100).roundToInt()}%"
                OriginSlider(
                    "Refuerzo de graves", percent, Effects.bass, color, Effects::changeBass,
                    Modifier.weight(1f).padding(horizontal = 8.dp).height(44.dp), origin = 0f,
                )
                Text(percent, Modifier.size(width = 44.dp, height = 20.dp), fontSize = 14.sp, textAlign = TextAlign.End)
            }
        }
    }
}

@Composable
private fun HdCard(accent: Color) {
    Row(
        Modifier.padding(horizontal = 16.dp).padding(bottom = 14.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(if (Effects.hd) accent.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.06f))
            .clickable { Effects.turnHd(!Effects.hd) }
            .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Sonido HD", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = if (Effects.hd) accent else Paper)
            Text(
                "Más cuerpo en los graves, voces y agudos más claros y más amplitud, sin que sature. El archivo no se toca.",
                fontSize = 13.sp, lineHeight = 17.sp, color = Muted,
            )
        }
        Switch(
            Effects.hd, Effects::turnHd,
            Modifier.padding(start = 8.dp).semantics { contentDescription = "Sonido HD" },
            colors = SwitchDefaults.colors(checkedTrackColor = accent, checkedThumbColor = Ink),
        )
    }
}

/** Cómo queda el sonido: arriba de la línea se suben esas frecuencias, abajo se bajan. */
@Composable
private fun EqCurve(accent: Color, modifier: Modifier) {
    val settings = Effects.settings
    // Se lee para redibujar cuando cambia algo.
    Effects.levels
    Effects.bass
    Effects.enabled
    Canvas(modifier.semantics { contentDescription = "Curva del ecualizador" }) {
        val range = Effects.MAX_DB
        fun y(db: Float) = center.y - db.coerceIn(-range, range) / range * (size.height / 2)
        drawLine(Color.White.copy(alpha = 0.18f), Offset(0f, center.y), Offset(size.width, center.y), 1.dp.toPx())
        listOf(100f, 1000f, 10000f).forEach { hz ->
            val x = (kotlin.math.log10(hz / 20f) / 3f) * size.width
            drawLine(Color.White.copy(alpha = 0.08f), Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
        }
        val path = androidx.compose.ui.graphics.Path()
        val steps = 90
        for (i in 0..steps) {
            val x = size.width * i / steps
            val hz = 20f * 1000f.pow(i / steps.toFloat())
            val db = if (settings.enabled) Effects.gainAt(hz) - settings.preamp else 0f
            if (i == 0) path.moveTo(x, y(db)) else path.lineTo(x, y(db))
        }
        val line = if (settings.enabled) accent else Muted
        val fill = androidx.compose.ui.graphics.Path().apply {
            addPath(path)
            lineTo(size.width, center.y)
            lineTo(0f, center.y)
            close()
        }
        drawPath(fill, line.copy(alpha = 0.18f))
        drawPath(path, line, style = androidx.compose.ui.graphics.drawscope.Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
    }
}
