package com.nullxoid.android.edge

import android.animation.ValueAnimator
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nullxoid.android.edge.vault.JournalPrefs
import kotlinx.coroutines.delay

internal val LocalMotionAllowed = staticCompositionLocalOf { false }
internal val LocalScrollHaptics = staticCompositionLocalOf { false }
internal val LocalMilestoneSaved = staticCompositionLocalOf<() -> Unit> { {} }

@Composable
private fun systemMotion(): Boolean {
    val resolver = LocalView.current.context.contentResolver
    var enabled by remember { mutableStateOf(ValueAnimator.areAnimatorsEnabled()) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                enabled = ValueAnimator.areAnimatorsEnabled() &&
                    Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
            }
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        observer.onChange(false)
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return enabled
}

@Composable
internal fun NavigationFeedback(epoch: Long, open: Boolean, prefs: JournalPrefs, content: @Composable (Boolean) -> Unit) {
    val motion = systemMotion() && prefs.motion && open
    val eligible = open && prefs.celebration != "Quiet"
    val view = LocalView.current
    // A successful write explicitly raises this ephemeral event. Never infer one from a
    // saved record, state restoration or the last persistent success message.
    var flash by remember(epoch, eligible) { mutableStateOf<Any?>(null) }
    val acknowledge = remember(epoch, eligible, motion, prefs.celebration, view) {
        {
            if (eligible) {
                flash = Any()
                if (motion) view.performHapticFeedback(
                    if (prefs.celebration == "Celebratory") HapticFeedbackConstants.CONFIRM
                    else HapticFeedbackConstants.CLOCK_TICK)
            }
            Unit
        }
    }
    LaunchedEffect(flash) {
        if (flash != null) {
            delay(if (prefs.celebration == "Celebratory") 1800 else 1200)
            flash = null
        }
    }
    CompositionLocalProvider(LocalMotionAllowed provides motion,
        LocalScrollHaptics provides allowScrollFeedback(prefs.scrollHaptics, motion, prefs.celebration),
        LocalMilestoneSaved provides acknowledge) {
        content(eligible && flash != null)
    }
}

/** A static shadow, thin accretion disc and event horizon. Only active work clocks frames. */
@Composable
internal fun NullXoidOrb(state: OrbState, milestone: Boolean, diameter: Dp) {
    val locked = state == OrbState.LOCKED
    val gold = milestone && !locked
    val ring = when {
        gold -> Color(0xffffce66)
        locked -> Color(0xffe1e0eb)
        state == OrbState.READY || state.busy -> Color(0xffc6a1ff)
        else -> Color(0xffc8cedb)
    }
    val angle = if (state.busy && LocalMotionAllowed.current) {
        val loop = rememberInfiniteTransition(label = "Local work")
        loop.animateFloat(0f, 360f, infiniteRepeatable(tween(2100, easing = LinearEasing)), label = "Progress")
    } else null
    val tag = if (gold) "orb-milestone" else "orb-${state.name}"
    Canvas(Modifier.size(diameter).testTag(tag)) {
        val r = size.minDimension / 2f
        fun point(x: Float, y: Float) = center + Offset(x * r, y * r)
        val halo = Brush.radialGradient(listOf(ring, ring.copy(alpha = .47f), Color.Transparent), center, r)
        drawCircle(halo)
        drawCircle(Color(0xff181325), .79f * r)
        if (!locked) {
            rotate(-17f) {
                val disc = Brush.horizontalGradient(listOf(ring.copy(alpha = .2f), Color.White, ring, Color.White, ring.copy(alpha = .2f)))
                drawOval(disc, point(-.99f,-.21f), Size(1.98f*r,.42f*r), style = Stroke(.08f*r))
                drawOval(ring, point(-.96f,-.14f), Size(1.92f*r,.28f*r), style = Stroke(.022f*r))
            }
        }
        drawCircle(halo, r * .69f)
        drawCircle(Color(0xff08070e), r * .59f)
        drawCircle(ring, r * .64f, style = Stroke(r * .08f))
        drawArc(Color.White.copy(alpha = .9f), 194f, 105f, false, point(-.61f,-.61f),
            Size(1.22f*r,1.22f*r), style = Stroke(.034f*r, cap=StrokeCap.Round))
        if (locked) {
            drawArc(ring, 180f, 180f, false, point(-.16f,-.33f), Size(.32f*r,.46f*r), style = Stroke(.07f*r))
            drawRoundRect(ring, point(-.26f,-.1f), Size(.52f*r,.4f*r), androidx.compose.ui.geometry.CornerRadius(.055f*r))
            drawCircle(Color.Black, .054f*r, point(0f,.06f))
        } else {
            rotate(-17f) {
                drawArc(Brush.horizontalGradient(listOf(ring,Color.White,ring)), 0f,180f,false,
                    point(-.97f,-.19f),Size(1.94f*r,.38f*r),style=Stroke(.07f*r,cap=StrokeCap.Round))
            }
            if (state.busy) drawArc(ring, (angle?.value ?: 0f) - 75f, 110f, false,
                point(-.91f,-.91f), Size(1.82f*r,1.82f*r), style=Stroke(.08f*r, cap=StrokeCap.Round))
        }
    }
}

@Composable
internal fun DestinationSymbol(page: EdgePage, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(22.dp)) {
        val u = size.width / 24
        val outline = Stroke(1.8f*u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun line(x: Float, y: Float, x2: Float, y2: Float) =
            drawLine(color, Offset(x*u,y*u), Offset(x2*u,y2*u), outline.width, StrokeCap.Round)
        when (page) {
            EdgePage.JOURNAL -> {
                drawRoundRect(color, Offset(4*u,2*u), Size(16*u,20*u), androidx.compose.ui.geometry.CornerRadius(3*u), style=outline)
                line(8f,2f,8f,22f)
                line(12f,8f,16f,8f)
            }
            EdgePage.DISCUSS -> {
                val shape = Path().apply {
                    moveTo(5*u,16*u); cubicTo(-1*u,9*u,5*u,3*u,12*u,3*u)
                    cubicTo(25*u,3*u,25*u,19*u,12*u,19*u)
                    lineTo(10*u,19*u); lineTo(4*u,22*u); close()
                }
                drawPath(shape,color,style=outline)
                for (i in 0..2) drawCircle(color, u, Offset((8+4*i)*u,11*u))
            }
            EdgePage.SEARCH -> {
                drawCircle(color,7*u,Offset(10*u,10*u),style=outline)
                line(15f,15f,21f,21f)
            }
            EdgePage.CALENDAR -> {
                drawRoundRect(color, Offset(3*u,5*u), Size(18*u,16*u),
                    androidx.compose.ui.geometry.CornerRadius(3*u), style = outline)
                line(7f, 3f, 7f, 7f)
                line(17f, 3f, 17f, 7f)
                line(3f, 10f, 21f, 10f)
                line(9f, 15f, 11f, 17f)
                line(11f, 17f, 15f, 13f)
            }
            EdgePage.MEMORY -> {
                val bookmark = Path().apply {
                    moveTo(5*u,3*u); lineTo(19*u,3*u); lineTo(19*u,21*u)
                    lineTo(12*u,16*u); lineTo(5*u,21*u); close()
                }
                drawPath(bookmark,color,style=outline)
                line(9f,8f,15f,8f)
            }
            EdgePage.SETTINGS -> {
                repeat(3) { i ->
                    val x = if(i == 1) 16f else 8f
                    val y = 5f + 7*i
                    line(2f,y,x-2.5f,y); line(x+2.5f,y,22f,y)
                    drawCircle(color, 2.4f*u, Offset(x*u,y*u),style=outline)
                }
            }
        }
    }
}
