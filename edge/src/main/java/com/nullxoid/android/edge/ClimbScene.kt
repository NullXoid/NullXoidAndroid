package com.nullxoid.android.edge

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.unit.dp
import com.nullxoid.android.edge.vault.*
import kotlin.math.*
import kotlin.random.Random

private data class Sky(val high:Color,val glow:Color,val ridge:Color,val light:Color)
private fun palette(g:HabitGoal)=when(g) {
    HabitGoal.STOP -> Sky(Color(0xff16102e),Color(0xff9264be),Color(0xff362350),Color(0xffffebc7))
    HabitGoal.BUILD -> Sky(Color(0xff111432),Color(0xff6c67ce),Color(0xff242153),Color(0xffb3edff))
    HabitGoal.REDUCE -> Sky(Color(0xff102239),Color(0xff43a99a),Color(0xff104041),Color(0xffd9ffb5))
    HabitGoal.MONITOR -> Sky(Color(0xff0b1534),Color(0xff3764a6),Color(0xff192149),Color(0xffa6eeff))
}

internal fun climbFraction(total:Int):Float {
    var prev=0
    ClimbProgress.milestones.forEachIndexed { i,n ->
        if(total<=n)return (i+(total-prev).coerceAtLeast(0).toFloat()/(n-prev))/5f
        prev=n
    }
    return 1f
}

@Composable
internal fun ClimbScene(goal:HabitGoal,p:Progress,celebrate:Boolean,event:String?,settled:()->Unit) {
    val sky=remember(goal){palette(goal)}
    val stars=remember { Random(32).let { random -> List(104){Offset(random.nextFloat(),random.nextFloat()*.76f)} } }
    val reduced=!LocalMotionAllowed.current || !celebrate
    val phase=remember(event,reduced) { Animatable(if(event==null || reduced)1f else 0f) }
    LaunchedEffect(phase){
        if(phase.value==0f)phase.animateTo(1f,tween(if(p.last==Outcome.RESET)760 else 440))
        if(event!=null)settled()
    }
    val relief=p.last==Outcome.RESET && p.pending==null
    val color=sky.light
    Canvas(Modifier.fillMaxWidth().heightIn(148.dp,236.dp).aspectRatio(2.08f).clip(RoundedCornerShape(20.dp))) {
        val w=size.width;val h=size.height
        val u=min(w/340,h/158)
        val stage=phase.value
        drawRect(Brush.verticalGradient(listOf(sky.high,sky.glow,sky.high)))
        val moon=Offset(w*.78f,h*.244f)
        val r=22*u
        drawCircle(Brush.radialGradient(listOf(color.copy(.85f),sky.glow.copy(.55f),Color.Transparent),moon,r*3.8f),r*3.8f,moon)
        for((i,star) in stars.withIndex())drawCircle(color.copy(if(i%7==0).98f else .46f),if(i%7==0)u else u*.5f,Offset(w*star.x,h*star.y))
        fun sparkle(pos:Offset,s:Float) {
            drawLine(color,pos-Offset(s,0f),pos+Offset(s,0f),u)
            drawLine(Color.White,pos-Offset(0f,s*1.3f),pos+Offset(0f,s*1.3f),u)
            drawCircle(Color.White,1.3f*u,pos)
        }
        if(goal!=HabitGoal.MONITOR) {
            drawCircle(Brush.verticalGradient(listOf(sky.high,sky.ridge,color),moon.y-r,moon.y+r*1.4f),r,moon)
            drawCircle(color,r,moon,style=Stroke(u*.7f))
            if(goal!=HabitGoal.REDUCE)rotate(-20f,moon){
                for(i in 0..4){
                    val dx=(1.72f+i*.14f)*r
                    drawArc(color.copy(if(i==0)1f else .4f),-52f,284f,false,moon-Offset(dx,r*.23f),
                        Size(2*dx,r*.46f),style=Stroke(if(i==0)1.3f*u else .42f*u))
                }
                sparkle(moon+Offset(r*.96f,r*.19f),3*u)
            }
        }
        for(k in 0..2) {
            val random=Random(77+k)
            val path=Path().apply{
                moveTo(0f,h)
                for(j in 0..19)lineTo(j*w/19,h*(.41f+k*.147f+random.nextFloat()*.18f-.006f*j))
                lineTo(w,h);close()
            }
            drawPath(path,lerp(sky.ridge,sky.high,.38f*k).copy(.56f+.2f*k))
        }
        for(i in 0..82){
            val x=w*i/82;val y=h*(.91f-.18f*i/82)
            val s=(4+i*29%15)*u
            drawPath(Path().apply{moveTo(x,y-s);lineTo(x+s*.24f,y);lineTo(x-s*.24f,y);close()},sky.high.copy(.68f))
        }
        if(goal==HabitGoal.MONITOR){
            val base=Offset(.73f*w,h*.77f)
            drawArc(sky.high,180f,180f,true,base-Offset(30*u,30*u),Size(60*u,60*u))
            drawArc(color,180f,180f,false,base-Offset(30*u,30*u),Size(60*u,60*u),style=Stroke(1.1f*u))
            drawRect(sky.ridge,base-Offset(30*u,0f),Size(60*u,22*u))
            for(i in -2..2)drawRect(color,base+Offset((i*11-3)*u,7*u),Size(6*u,3*u))
            val axis=base-Offset(0f,u*20)
            rotate(-15f*(1-stage),axis) {
                drawLine(color,axis,axis-Offset(23*u,24*u),9*u)
                drawLine(Color.White,axis-Offset(28*u,20*u),axis-Offset(18*u,30*u),3*u)
            }
            for(j in 0 until min(p.total,26))sparkle(Offset(w*(.07f+(j*37%49)/100f),h*(.13f+(j*23%52)/100f)),3*u)
            return@Canvas
        }
        val curve=goal==HabitGoal.REDUCE
        fun y(t:Float)=h*(.92f-.53f*t+if(curve).044f*sin(13f*t) else 0f)
        fun floor(t:Float)=if(curve)y(t) else y(kotlin.math.floor(t*18)/18f)
        val ridge=Path().apply {
            moveTo(0f,y(0f))
            val n=if(curve)100 else 18
            for(j in 1..n){
                val t=j.toFloat()/n
                if(!curve)lineTo(t*w,y((j-1).toFloat()/n))
                lineTo(t*w,y(t))
            }
        }
        drawPath(Path().apply{addPath(ridge);lineTo(w,h);lineTo(0f,h);close()},Brush.verticalGradient(listOf(sky.glow,sky.high),h*.41f,h))
        drawPath(ridge,sky.glow,style=Stroke(2*u))
        val end=.2f+.74f*climbFraction(p.total)
        val stride=if(p.last==Outcome.WIN)1-stage else 0f
        val t=end-.036f*stride
        clipRect(right=w*t+5*u){
            for(i in 1..4)drawPath(ridge,color.copy(.09f),style=Stroke((3+i*2)*u))
            drawPath(ridge,color,style=Stroke(2.1f*u))
        }
        val now=Offset(t*w,floor(t)-abs(sin(stride*PI)).toFloat()*6*u)
        val points=p.points.takeLast(3)
        points.forEachIndexed { i,pt ->
            val x=(.09f+.74f*climbFraction(pt.step)).coerceAtMost(end-(points.size-i)*.105f)
            val feet=Offset(x*w,floor(x))
            if(relief) {
                val path=Path().apply{
                    moveTo(feet.x,feet.y-13*u)
                    quadraticTo((feet.x+now.x)/2,now.y-37*u,now.x,now.y-17*u)
                }
                val line=PathMeasure().apply{setPath(path,false)}
                val part=Path()
                line.getSegment(0f,line.length*stage,part,true)
                drawPath(part,color.copy(.7f),style=Stroke(u))
            }
            runner(feet,u*.67f,color.copy(if(relief).87f else .55f),0f)
            sparkle(feet-Offset(0f,28*u),2.2f*u)
        }
        runner(now,u,Color.White,stride)
    }
}

private fun DrawScope.runner(foot:Offset,s:Float,ink:Color,phase:Float) {
    fun point(x:Float,y:Float)=foot+Offset(x*s,-y*s)
    fun limb(a:Offset,b:Offset)=drawLine(ink,a,b,3.3f*s,StrokeCap.Round)
    val hip=point(0f,11f)
    val shoulder=point(3f,21f)
    val flex=sin(phase*PI).toFloat()*5
    drawCircle(ink.copy(alpha=ink.alpha*.1f),12*s,shoulder)
    drawCircle(ink,3.7f*s,point(4f,27f))
    limb(hip,shoulder)
    limb(shoulder,point(9f,17f))
    limb(point(9f,17f),point(13f,21f+flex))
    limb(shoulder,point(-6f,16f))
    limb(hip,point(-6f+flex,1f))
    limb(hip,point(8f,12f+flex))
    limb(point(8f,12f+flex),point(9f-flex,5f))
    drawPath(Path().apply{
        moveTo(shoulder.x,shoulder.y)
        quadraticTo(foot.x-8*s,foot.y-(17+flex)*s,foot.x-17*s,foot.y-24*s)
        quadraticTo(foot.x-6*s,foot.y-15*s,shoulder.x,shoulder.y+2*s)
    },if(ink==Color.White)Color(0xffffcb6d) else ink)
}
