package com.nullxoid.android.edge

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nullxoid.android.edge.vault.*
import java.time.ZoneId
import kotlinx.coroutines.CancellationException

/** Absolute minute coordinates keep midnight-crossing intervals on the same axis. */
internal class ConflictAxis(val from: Int,val until: Int) {
    val left=Math.floorDiv(from-15,30)*30
    val right=Math.floorDiv(until+44,30)*30
    fun fraction(point:Int)=((point-left).toFloat()/(right-left)).coerceIn(0f,1f)
    fun label(point: Int, full: Boolean): String {
        val offset=when {
            point<0 -> " · previous day"
            point>=2880 -> " · two days later"
            point>=1440 -> " · next day"
            else -> ""
        }
        return displayMinute(Math.floorMod(point,1440),full)+offset
    }
}

@Composable
internal fun ConflictChart(time: PlanTime,conflict: Conflicts) {
    val colors=MaterialTheme.colorScheme
    val full=LocalFullClock.current
    val axis=ConflictAxis(time.start(),time.end()+if(time.overnight())1440 else 0)
    val hits=conflict.intervals
    val accent=colors.primary
    val warning=colors.error
    Surface(Modifier.fillMaxWidth().arrive(),shape=RoundedCornerShape(18.dp),color=colors.surfaceContainerLow) {
        Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
            Text("Overlaps other plans by "+PlanTime.duration(conflict.minutes),color=warning,
                style=MaterialTheme.typography.titleMedium)
            Text("Proposed · "+axis.label(axis.from,full)+" – "+axis.label(axis.until,full),
                style=MaterialTheme.typography.labelLarge,color=accent)
            Canvas(Modifier.fillMaxWidth().height(50.dp)) {
                val h=size.height
                fun x(at:Int)=axis.fraction(at)*size.width
                fun bar(a:Int,b:Int,y:Float,height:Float,col:androidx.compose.ui.graphics.Color) {
                    val w=(x(b)-x(a)).coerceAtLeast(1f)
                    drawRoundRect(col,Offset(x(a),h*y),Size(w,h*height),CornerRadius(6.dp.toPx()))
                }
                for(n in 0..6) {
                    val x=size.width*n/6
                    drawLine(colors.outlineVariant,Offset(x,0f),Offset(x,h),1.dp.toPx())
                }
                bar(axis.from,axis.until,.08f,.31f,accent)
                for((start,end) in hits) {
                    bar(start,end,.61f,.31f,warning)
                    val left=x(maxOf(start,axis.from))
                    val right=x(minOf(end,axis.until))
                    drawRect(warning.copy(alpha=.22f),Offset(left,0f),Size(right-left,h))
                    drawLine(warning,Offset(left,h*.39f),Offset(left,h*.61f),1.dp.toPx())
                    drawLine(warning,Offset(right,h*.39f),Offset(right,h*.61f),1.dp.toPx())
                }
            }
            Text(hits.take(3).joinToString("\n") { (from,until) ->
                "Busy · "+axis.label(from,full)+" – "+axis.label(until,full)
            },color=warning,style=MaterialTheme.typography.bodyMedium,fontWeight=FontWeight.Medium)
            if(hits.size>3) Text("And "+(hits.size-3)+" more busy intervals",style=MaterialTheme.typography.labelMedium)
        }
    }
}

/** Direct calendar edits remain manual. Checks are advisory. Never load another plan's title. */
@Composable
internal fun EditConflictPreview(controller: VaultController, candidate: PlanItem, onChange: (PlanTime)->Unit) {
    val version by controller.searchVersion.collectAsState()
    var result by remember(candidate.day,candidate.time,candidate.id,version) { mutableStateOf<Conflicts?>(null) }
    var error by remember(candidate.day,candidate.time,candidate.id,version) { mutableStateOf(false) }
    LaunchedEffect(candidate.day,candidate.time,candidate.id,version) {
        try {
            result=controller.readForScreen { db,signal ->
                db.readPlanning(signal) { it.conflicts(candidate,ZoneId.systemDefault()) }
            }
        } catch(cancel: CancellationException) { throw cancel }
        catch(_: Exception) { error=true }
    }
    val conflicts=result
    if(error) Text("Could not check the schedule. Review the time in Calendar.")
    else if(conflicts?.uncertain==true) Text("A clock change affects this interval. Review the time manually.")
    else if(conflicts!=null && conflicts.minutes>0) {
        ConflictChart(candidate.time,conflicts)
        conflicts.alternative?.let { slot ->
            OutlinedButton({onChange(slot)}) { Text("Try "+slot.clockLabel(candidate.day)) }
        }
        Text("Saving these times keeps the overlap.",style=MaterialTheme.typography.bodySmall)
    }
}
