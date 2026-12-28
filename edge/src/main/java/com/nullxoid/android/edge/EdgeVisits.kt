package com.nullxoid.android.edge

import androidx.compose.runtime.*
import com.nullxoid.android.edge.vault.ClimbTarget
import com.nullxoid.android.edge.vault.CardAnchor
import com.nullxoid.android.edge.vault.PlanTarget
import java.time.LocalDate

/** References and positions only. Never keep a private composition or persist a navigation bundle. */
internal class CalendarVisit(
    var day: LocalDate = LocalDate.now(), var tab: Int = 0, var target: PlanTarget? = null, initialClimb:ClimbTarget?=null
) {
    var climb by mutableStateOf(initialClimb)
    var timeline by mutableStateOf(true)
    var collapsed by mutableStateOf(true)
    var expanded by mutableStateOf<String?>(null)
    var position: ListPosition? = null
}

internal data class ListPosition(val index: Int, val offset: Int, val key: String?)
internal class Caller(val page: EdgePage, val calendar: CalendarVisit, val editor: Boolean,
                      val cards: CardAnchor?, val memory: String?)

internal data class ChatPosition(val chat: String, val page: Int, val sequence: Long, val offset: Int,
                                val focus: Long?)

internal class EdgeVisits {
    var chat: ChatPosition?=null
    private val callers = ArrayDeque<Caller>()
    var available by mutableStateOf(false)
        private set
    var calendar by mutableStateOf(CalendarVisit())
    var instance by mutableLongStateOf(0)
        private set
    var direction by mutableIntStateOf(0)
        private set

    fun push(from: Caller) {
        if (callers.size == 8) callers.removeFirst()
        callers.addLast(from)
        available = true
        direction = 1
        instance++
    }

    fun pop(): Caller? {
        val previous = callers.removeLastOrNull() ?: return null
        available = callers.isNotEmpty()
        direction = -1
        instance++
        calendar = previous.calendar
        return previous
    }

    fun root() {
        callers.clear()
        available = false
        direction = 0
        instance++
    }
}
