package com.nullxoid.android.edge

import androidx.compose.runtime.*
import com.nullxoid.android.edge.vault.*
import java.time.LocalDate

/** Visible-session bookmarks. No saved-state bundle, loaded record, view or approval. */
internal class CalendarVisit(
    var day: LocalDate = LocalDate.now(), tab: Int = 0, var target: PlanTarget? = null, initialClimb:ClimbTarget?=null
) {
    var tab by mutableIntStateOf(tab.takeIf { it in 0..2 } ?: 0)
    var climb by mutableStateOf(initialClimb)
    var timeline by mutableStateOf(true)
    var collapsed by mutableStateOf(true)
    var expanded by mutableStateOf<String?>(null)
    var position: ListPosition? = null
}

internal data class ListPosition(val index: Int, val offset: Int, val key: String?)
internal class Caller(val page: EdgePage, val calendar: CalendarVisit, val editor: Boolean,
                      val cards: CardAnchor?, val memory: String?, val source:PlanSource?=null,
                      val search:SearchSession?=null)

internal data class ChatPosition(val chat: String, val page: Int, val sequence: Long, val offset: Int,
                                val focus: Long?)

internal val EdgePage.pagerIndex: Int? get() = when(this) {
    EdgePage.JOURNAL -> 0
    EdgePage.DISCUSS -> 1
    else -> null
}
internal fun pagerPage(index:Int) = when(index) {
    0 -> EdgePage.JOURNAL
    1 -> EdgePage.DISCUSS
    else -> error("Unknown page")
}

/** Single owner of the displayed destination. A detached pager never supplies Back's fallback. */
internal class EdgeVisits {
    private val callers = ArrayDeque<Caller>()
    var page by mutableStateOf(EdgePage.CALENDAR)
        private set
    var editor by mutableStateOf(false)
    var cards by mutableStateOf<CardAnchor?>(null)
    var memory by mutableStateOf<String?>(null)
    var source by mutableStateOf<PlanSource?>(null)
    var searching by mutableStateOf(SearchSession())
        private set
    val browsing = BrowserSession()
    var chat: ChatPosition?=null
    var calendar by mutableStateOf(CalendarVisit())
    var available by mutableStateOf(false)
        private set
    var instance by mutableLongStateOf(0)
        private set
    var direction by mutableIntStateOf(0)
        private set
    var instant by mutableStateOf(true)
        private set
    val canBack get() = available || editor || page!=EdgePage.CALENDAR || calendar.tab!=0
    val parent get() = callers.lastOrNull()?.page ?: EdgePage.CALENDAR

    private fun select(dest:EdgePage, edit:Boolean=false) {
        page=dest
        editor=edit
        cards=null
        memory=null
        source=null
    }
    fun follow(dest:EdgePage, edit:Boolean=false, anchor:CardAnchor?=cards) {
        if(dest==EdgePage.SEARCH && page==dest)return
        push(Caller(page,calendar,editor,anchor,memory,source,searching.takeIf{page==EdgePage.SEARCH}))
        if(dest==EdgePage.SEARCH) searching=SearchSession()
        select(dest,edit)
    }
    fun push(from: Caller) {
        if (callers.size == 8) callers.removeFirst()
        callers.addLast(from)
        available=true
        direction=1
        instant=false
        instance++
    }
    fun pop(): Caller? {
        val previous=callers.removeLastOrNull() ?: return null
        available=callers.isNotEmpty()
        direction=-1
        instant=false
        instance++
        calendar=previous.calendar
        select(previous.page,previous.editor)
        memory=previous.memory
        source=previous.source
        cards=previous.cards
        previous.search?.let { searching=it }
        return previous
    }
    fun resume(area:ReturnArea) {
        when(area) {
            ReturnArea.HABITS -> root(EdgePage.CALENDAR,2)
            ReturnArea.ROUTINES -> root(EdgePage.CALENDAR,1)
            ReturnArea.JOURNAL -> root(EdgePage.JOURNAL)
            ReturnArea.DISCUSS -> root(EdgePage.DISCUSS)
            ReturnArea.MEMORY -> root(EdgePage.MEMORY)
            ReturnArea.UNIVERSE -> {
                root(EdgePage.JOURNAL)
                val zone=java.time.ZoneId.systemDefault()
                browsing.universe=UniverseVisit(java.time.YearMonth.now(zone),zone)
            }
        }
        instant=true
    }

    /** A committed root selection resets detail callers. Search always has a caller. */
    fun choose(dest:EdgePage, today:LocalDate=LocalDate.now()):Boolean {
        if(dest==EdgePage.SEARCH) {
            if(page==dest)return false
            follow(dest)
        } else {
            if(page==dest && !available && !editor && browsing.universe==null &&
                (dest!=EdgePage.CALENDAR || (calendar.tab==0 && calendar.day==today)))return false
            root(dest)
        }
        return true
    }

    fun back() {
        if(!canBack || pop()!=null)return
        root()
        direction=-1
    }
    fun root(dest:EdgePage=EdgePage.CALENDAR,tab:Int=0) {
        callers.clear()
        available=false
        direction=0
        instant=false
        instance++
        select(dest)
        searching=SearchSession()
        calendar=CalendarVisit(tab=tab)
        browsing.universe=null
    }
}
