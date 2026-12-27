package com.nullxoid.android.edge

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nullxoid.android.edge.vault.*
import java.time.LocalDate
import java.time.LocalDateTime

internal fun PlanItem.timelineMinute(day: LocalDate): Int = when {
    this.day<day -> start-1440
    task && end>=0 -> end
    start>=0 -> start
    end>=0 -> end
    else -> 1440
}

internal fun PlanItem.inProgress(day: LocalDate, minute: Int): Boolean {
    if(task || done || start<0 || end<0 || day!=this.day && day!=this.day.plusDays(1)) return false
    val offset=if(this.day<day) -1440 else 0
    return minute in start+offset until end+offset+(if(time.overnight()) 1440 else 0)
}

internal class TimelineOrder(agenda: Agenda,day: LocalDate,now: LocalDateTime) {
    val sorted=(agenda.overnight+agenda.items).sortedWith(
        compareBy<PlanItem> { it.timelineMinute(day) }.thenBy { it.done }.thenBy { it.id })
    val minute=if(day==now.toLocalDate()) now.hour*60+now.minute else -1
    val timed=sorted.takeWhile { it.timelineMinute(day)<1440 }
    val split=timed.indexOfFirst { it.timelineMinute(day)>minute }.let { if(it==-1) timed.size else it }
    fun index(id: String): Int? {
        val row=sorted.indexOfFirst { it.id==id }
        if(row<0) return null
        return 1+row+(if(minute>=0 && row>=split) 1 else 0)+(if(row>=timed.size) 1 else 0)
    }
}

internal fun LazyListScope.dayTimeline(order: TimelineOrder,agenda: Agenda,day: LocalDate,
    pins: Set<String>,visit: CalendarVisit,focus: FocusRequester,select: (LocalDate)->Unit,
    detail: @Composable (PlanItem)->Unit) {
    val minute=order.minute
    val timed=order.timed
    val split=order.split
    val sorted=order.sorted
    item { Text("Timeline",style=MaterialTheme.typography.titleMedium) }
    fun rows(plans: List<PlanItem>) {
        items(plans,key={ "when-"+it.id }) { plan ->
            TimelineItem(plan,day,minute,plan.id in pins,plan.id in agenda.linked,visit,focus,select,detail)
        }
    }
    rows(timed.take(split))
    if(minute>=0) item("now") {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            val accent=MaterialTheme.colorScheme.primary
            Canvas(Modifier.size(24.dp)) {
                drawCircle(accent.copy(alpha=.18f),10.dp.toPx())
                drawCircle(accent,5.dp.toPx())
            }
            Text("Now · "+displayMinute(minute,LocalFullClock.current),color=accent,
                style=MaterialTheme.typography.labelLarge)
            HorizontalDivider(Modifier.weight(1f),color=accent)
        }
    }
    rows(timed.drop(split))
    if(timed.size<sorted.size) {
        item { Text("Any time",style=MaterialTheme.typography.titleMedium) }
        rows(sorted.drop(timed.size))
    }
}

@Composable
private fun TimelineItem(plan: PlanItem,day: LocalDate,minute: Int,pinned: Boolean,linked: Boolean,
                         visit: CalendarVisit,focus: FocusRequester,select: (LocalDate)->Unit, detail: @Composable (PlanItem)->Unit) {
    val expanded=visit.expanded==plan.id && plan.day==day
    val carry=plan.day<day
    val active=minute>=0 && plan.inProgress(day,minute)
    val colors=MaterialTheme.colorScheme
    val ink=if(plan.done) colors.onSurfaceVariant else colors.primary
    Row(Modifier.fillMaxWidth().drawBehind {
            val x=12.dp.toPx()
            val y=24.dp.toPx()
            val r=6.dp.toPx()
            val line=colors.outlineVariant
            drawLine(line,Offset(x,-5.dp.toPx()),Offset(x,y-r),1.4.dp.toPx())
            drawLine(line,Offset(x,y+r),Offset(x,size.height+5.dp.toPx()),1.4.dp.toPx())
            drawCircle(ink,r,Offset(x,y),style=Stroke(1.6.dp.toPx()))
            if(plan.done || active) drawCircle(ink,3.dp.toPx(),Offset(x,y))
    }) {
        Spacer(Modifier.width(32.dp))
        val shape=RoundedCornerShape(18.dp)
        Column(Modifier.weight(1f).then(if(LocalMotionAllowed.current) Modifier.animateContentSize(tween(175)) else Modifier)) {
            Surface(Modifier.fillMaxWidth(),shape=shape,
                color=if(active) colors.primaryContainer else colors.surfaceContainer) {
                Row(Modifier.then(if(expanded) Modifier.focusRequester(focus) else Modifier).semantics { stateDescription=if(carry) "From yesterday" else if(expanded) "Expanded" else "Collapsed" }
                    .clickable(role=Role.Button,onClickLabel=if(carry) "Open previous day" else "Toggle details") {
                        if(carry) select(plan.day) else visit.expanded=if(expanded) null else plan.id
                    }.heightIn(min=60.dp).padding(horizontal=14.dp,vertical=10.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    Column(Modifier.weight(1f)) {
                        val kind=when {
                            plan.done -> "Done"
                            active -> "In progress"
                            pinned -> "Priority"
                            plan.task -> "Task"
                            else -> "Activity"
                        }
                        val time=if(carry) "From yesterday · Until "+displayMinute(plan.end,LocalFullClock.current)
                            else plan.clockLabel()
                        Text("$kind · $time",style=MaterialTheme.typography.labelMedium,
                            color=if(active) colors.onPrimaryContainer else ink)
                        Text(plan.title,style=MaterialTheme.typography.bodyLarge,fontWeight=FontWeight.Medium)
                    }
                    if(linked) LineIcon(Glyph.LINK)
                    LineIcon(if(carry) Glyph.LEFT else if(expanded) Glyph.UP else Glyph.DOWN)
                }
            }
            if(expanded) {
                Spacer(Modifier.height(4.dp))
                detail(plan)
            }
        }
    }
}
