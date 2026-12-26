package com.nullxoid.android.edge.vault

import java.time.LocalDate
import java.time.ZoneId

internal enum class PlanQuestion(val prompt: String) {
    LENGTH("How long is this block?"), WHEN("When is it scheduled?"),
    TITLE("What is the title?")
}

internal class OnceItem(item: PlanItem) {
    val id = item.id
    val revision = item.revision
    val day = item.day
    val time = item.time.takeIf { item.start >= 0 || item.end >= 0 }
    val task = item.task
    val title = item.title

    fun select(date: Boolean, clock: Boolean, name: Boolean) =
        SelectedFields(day.takeIf { date },time.takeIf { clock },task && clock,title.takeIf { name })
}

/** The local answer function can see only the visible fields. No item, vault or chat reference. */
internal class SelectedFields(val day: LocalDate?, val time: PlanTime?, val task: Boolean, val title: String?) {
    val timeText get() = time?.let {
        when {
            task -> it.taskLabel()
            it.start() < 0 -> "Ends " + PlanTime.clock(it.end())
            it.end() < 0 -> "Starts " + PlanTime.clock(it.start())
            else -> PlanTime.clock(it.start())+" – "+PlanTime.clock(it.end())+if (it.overnight()) " next day" else ""
        }
    }

    fun matches(other: SelectedFields) = day == other.day && time == other.time && task == other.task && title == other.title

    fun available(q: PlanQuestion) = when (q) {
        PlanQuestion.LENGTH -> day != null && time != null && !task && time.start() >= 0 && time.end() >= 0
        PlanQuestion.WHEN -> day != null || time != null
        PlanQuestion.TITLE -> title != null
    }

    fun answer(q: PlanQuestion, zone: ZoneId): String {
        require(available(q))
        return when (q) {
            PlanQuestion.LENGTH -> safeLength(checkNotNull(day),checkNotNull(time),zone)
                ?.let { if (it == 1) "1 minute" else "$it minutes" }
                ?: "Check the time in Calendar. A clock change makes this interval uncertain."
            PlanQuestion.WHEN -> listOfNotNull(day?.toString(),timeText).joinToString(" · ")
            PlanQuestion.TITLE -> checkNotNull(title)
        }
    }
}
