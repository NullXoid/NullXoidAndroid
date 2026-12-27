package com.nullxoid.android.edge

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** Move only the incoming surface. No outgoing vault content is held during a lock. */
@Composable
internal fun Modifier.arrive(key: Any = Unit, sheet: Boolean = false, direction: Int = 0): Modifier {
    if (!LocalMotionAllowed.current) return this
    val sign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -direction else direction
    val reveal = remember(key) { Animatable(0f) }
    LaunchedEffect(reveal) {
        reveal.animateTo(1f,tween(if (sheet) 210 else 165,easing=LinearOutSlowInEasing))
    }
    return graphicsLayer {
        val remaining = 1f-reveal.value
        translationY = if (sign==0) (if (sheet) 14.dp else 7.dp).toPx()*remaining else 0f
        translationX = sign*12.dp.toPx()*remaining
        alpha = 1f - .68f*remaining
    }
}

@Composable
internal fun PageHeading(label: String, modifier: Modifier = Modifier) {
    Text(label,modifier.semantics { heading() },
        style=MaterialTheme.typography.headlineMedium.copy(fontFamily=FontFamily.Serif))
}

internal enum class Glyph {
    BACK, CLOSE, LOCK, SEARCH, COMPOSE, MIC, CALENDAR, LEFT, RIGHT, DOWN, UP, SEND, STOP, EDIT, TRASH, MORE, LINK, LIST, TIME, STAR
}

internal fun DrawScope.drawSearchIcon(color: Color) {
    val u = size.width/24
    drawCircle(color,7*u,Offset(10*u,10*u),style=Stroke(1.85f*u))
    drawLine(color,Offset(15*u,15*u),Offset(21*u,21*u),1.85f*u,StrokeCap.Round)
}

/** Same 24-unit drawing grid and line weight as the dock. Labels belong to the button. */
@Composable
internal fun LineIcon(icon: Glyph, color: Color = LocalContentColor.current) {
    val mirrored = LocalLayoutDirection.current == LayoutDirection.Rtl &&
        (icon==Glyph.BACK || icon==Glyph.LEFT || icon==Glyph.RIGHT || icon==Glyph.SEND)
    Canvas(Modifier.size(22.dp).graphicsLayer { scaleX=if (mirrored) -1f else 1f }) {
        val u=size.width/24
        val stroke=Stroke(1.85f*u,cap=StrokeCap.Round,join=StrokeJoin.Round)
        fun point(x:Int,y:Int) = Offset(x*u,y*u)
        fun segment(a:Int,b:Int,c:Int,d:Int) =
            drawLine(color,point(a,b),point(c,d),stroke.width,StrokeCap.Round)
        fun box(x:Int,y:Int,w:Int,h:Int) =
            drawRoundRect(color,point(x,y),Size(w*u,h*u),CornerRadius(2*u),style=stroke)
        fun arch(x:Int,y:Int,w:Int,h:Int,angle:Float) =
            drawArc(color,angle,180f,false,point(x,y),Size(w*u,h*u),style=stroke)
        when (icon) {
            Glyph.STAR -> drawPath(Path().apply {
                moveTo(12*u,2*u)
                quadraticTo(13*u,11*u,22*u,12*u)
                quadraticTo(13*u,13*u,12*u,22*u)
                quadraticTo(11*u,13*u,2*u,12*u)
                quadraticTo(11*u,11*u,12*u,2*u)
                close()
            },color)
            Glyph.LIST -> for(y in listOf(6,12,18)) {
                drawCircle(color,1.4f*u,point(4,y));segment(9,y,21,y)
            }
            Glyph.TIME -> {
                drawCircle(color,9*u,point(12,12),style=stroke)
                segment(12,7,12,12);segment(12,12,16,14)
            }
            Glyph.MORE -> for (x in listOf(5,12,19)) drawCircle(color,1.65f*u,point(x,12))
            Glyph.LINK -> {
                val ring = CornerRadius(4.5f*u)
                drawRoundRect(color,point(1,8),Size(13*u,8*u),ring,style=stroke)
                drawRoundRect(color,point(10,8),Size(13*u,8*u),ring,style=stroke)
            }
            Glyph.BACK -> { segment(4,12,21,12);segment(4,12,11,5);segment(4,12,11,19) }
            Glyph.CLOSE -> { segment(6,6,18,18);segment(18,6,6,18) }
            Glyph.LOCK -> {
                box(4,10,16,12);arch(7,2,10,10,180f);segment(7,7,7,10);segment(17,7,17,10)
                segment(12,15,12,17)
            }
            Glyph.SEARCH -> drawSearchIcon(color)
            Glyph.COMPOSE, Glyph.EDIT -> {
                drawPath(Path().apply {
                    moveTo(4*u,16*u);lineTo(17*u,3*u);lineTo(21*u,7*u);lineTo(8*u,20*u)
                    lineTo(3*u,21*u);close()
                },color,style=stroke)
                segment(14,6,18,10)
                if (icon==Glyph.COMPOSE) { segment(3,6,9,6);segment(6,3,6,9) }
            }
            Glyph.MIC -> {
                drawRoundRect(color,point(9,2),Size(6*u,12*u),CornerRadius(3*u),style=stroke)
                arch(5,4,14,14,0f);segment(12,18,12,22);segment(9,22,15,22)
            }
            Glyph.CALENDAR -> {
                box(3,5,18,16);segment(7,3,7,7);segment(17,3,17,7);segment(3,10,21,10)
                drawCircle(color,1.5f*u,point(9,15))
            }
            Glyph.LEFT -> { segment(15,6,9,12);segment(9,12,15,18) }
            Glyph.RIGHT -> { segment(9,6,15,12);segment(15,12,9,18) }
            Glyph.DOWN -> { segment(7,10,12,15);segment(12,15,17,10) }
            Glyph.UP -> { segment(7,14,12,9);segment(12,9,17,14) }
            Glyph.SEND -> {
                drawPath(Path().apply {
                    moveTo(3*u,4*u);lineTo(22*u,12*u);lineTo(3*u,20*u)
                    lineTo(6*u,12*u);close()
                },color,style=stroke)
                segment(6,12,13,12)
            }
            Glyph.STOP -> drawRoundRect(color,point(5,5),Size(14*u,14*u),CornerRadius(2*u))
            Glyph.TRASH -> {
                segment(3,6,21,6);segment(9,3,15,3);box(6,6,12,15)
                segment(10,10,10,17);segment(14,10,14,17)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ToolButton(symbol: Glyph, label: String, enabled: Boolean = true, filled: Boolean = false,
                        action: () -> Unit) {
    TooltipBox(positionProvider=TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip={ PlainTooltip { Text(label) } },state=rememberTooltipState()) {
        val target=Modifier.size(48.dp).semantics { contentDescription=label }
        if (filled) FilledIconButton(onClick=action,modifier=target,enabled=enabled) { LineIcon(symbol) }
        else IconButton(onClick=action,modifier=target,enabled=enabled,
            colors=IconButtonDefaults.iconButtonColors(contentColor=MaterialTheme.colorScheme.primary)) {
            LineIcon(symbol)
        }
    }
}
