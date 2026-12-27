package com.nullxoid.android.edge.vault

import java.time.LocalDate
import java.time.ZoneId

internal class MoveBlocked(val reason: String) : IllegalStateException(reason)

internal fun PlanItem.moveLimit(timer: SessionTimer?): String? = when {
    done -> "Completed work stays on its recorded day."
    routineId!=null -> "This session belongs to a routine."
    timer?.source==id || timer?.task?.id==id -> "Finish or stop the linked timer before moving this plan."
    revision !in 1L until Int.MAX_VALUE.toLong() -> "Reopen the plan before moving it."
    else -> null
}

internal val PlanItem.fixedLength get() = !task && start>=0 && end>=0

/** Only the day and an optional new activity start are user inputs. */
internal data class MoveChoice(val day: LocalDate, val start: Int) {
    fun applyTo(original: PlanItem, zone: ZoneId): PlanItem {
        original.moveLimit(null)?.let { throw MoveBlocked(it) }
        if(day.year !in 1900..2100) throw MoveBlocked("Choose a day from 1900 through 2100.")
        if(day==original.day && start==original.start) throw MoveBlocked("Choose a different date or start time.")
        val changed=if(original.fixedLength) {
            val duration=safeLength(original.day,original.time,zone)
                ?: throw MoveBlocked("A clock change affects this activity. Use Edit to review the times.")
            if(start !in 0..1439) throw MoveBlocked("Choose a start time.")
            original.copy(day=day,start=start,end=(start+duration)%1440)
        } else {
            if(start!=original.start) throw MoveBlocked("Use Edit to change this time.")
            original.copy(day=day)
        }
        if(!changed.valid() || changed.time.overnight() && day.plusDays(1).year>2100)
            throw MoveBlocked("Choose a valid day and time.")
        if(changed.fixedLength) {
            if(safeLength(day,changed.time,zone)==null)
                throw MoveBlocked("A clock change affects this time. Choose another opening.")
        } else for(boundary in listOf(changed.start,changed.end)) {
            if(boundary>=0 && zone.rules.getValidOffsets(day.atStartOfDay().plusMinutes(boundary.toLong())).size!=1)
                throw MoveBlocked("That time is skipped or repeated on this date.")
        }
        return changed
    }
}

internal class MoveReview(val choice: MoveChoice,val item: PlanItem,val conflicts: Conflicts)
