package com.nullxoid.android.edge.vault

import com.nullxoid.android.edge.memory.WriterRef
import com.nullxoid.android.edge.organize.*
import java.time.LocalDate
import java.time.ZoneId

/** Only the selected original and accepted wording can be offered as titles. */
internal class PlanSource private constructor(
    val writer: WriterRef?, val original: String, val wording: String?,
    private val body: String, private val source: Source, private val mode: OutputMode?,
    private val stamp: Stamp?, private val ordinal: Int, private val span: Span?
) {
    companion object {
        fun entry(item: VaultEntry) = PlanSource(null,item.body,null,item.body,
            Source.Entry(item.id,item.revision),null,null,0,null)

        fun message(ref: WriterRef, text: String) = PlanSource(ref,text,null,text,
            Source.Chat(ref.chat,listOf(ref.sequence)),null,null,0,null)

        fun kept(view: Review, card: Card): PlanSource {
            val saved = requireNotNull(view.saved)
            require(card.choice == Choice.KEEP && saved.cards.any { it === card })
            val input = view.input
            val writer = (input.source as? Source.Chat)?.let { WriterRef(it.id,it.messages[card.span.body]) }
            return PlanSource(writer,input.quote(card.span),card.wording,input.bodies[card.span.body],
                input.source,view.mode,saved.stamp,card.number,card.span)
        }
    }

    internal val journalId get()=(source as? Source.Entry)?.id
    internal val setId get()=stamp?.id
    internal val cardNumber get()=ordinal.takeIf { stamp!=null }

    fun verify(data: OrganizationData) {
        if (mode == null) {
            data.checkSource(Reading(source,listOf(body)))
            return
        }
        // read validates selection order, the entry revision, source boundaries and the active chat.
        val live = data.read(source,mode)
        val sheet = checkNotNull(live.saved)
        check(sheet.stamp == stamp)
        val card = sheet.cards.single { it.number == ordinal }
        check(card.choice == Choice.KEEP && card.span == span && card.wording == wording)
        check(live.input.bodies[card.span.body] == body && live.input.quote(card.span) == original)
    }
}

internal enum class BlockScope(val label: String) {
    WRITER("Your message in this chat"), CHAT("Saved for this chat"), GLOBAL("Saved for all chats")
}

/** An ephemeral dependency on the exact winning assignment or approved revision. */
internal class WorkBlock(
    val minutes: Int, val scope: BlockScope, private val generation: Long, private val id: String,
    private val revision: Long, private val confirmed: Long, val expiry: Long?,
    private val chat: String, private val assignment: List<Pair<Long,String>> = emptyList()
) {
    val memoryKey get()=id.takeUnless { scope==BlockScope.WRITER }?.let { it to revision }
    fun validAt(now: Long) = confirmed <= now && (expiry == null || now < expiry)
    fun same(other: WorkBlock?) = other != null && minutes == other.minutes && scope == other.scope &&
        generation == other.generation && id == other.id && revision == other.revision &&
        confirmed == other.confirmed && expiry == other.expiry && chat == other.chat && assignment == other.assignment

    companion object {
        fun parse(text: String) = Regex("([1-9][0-9]{0,2}) minutes").matchEntire(text)
            ?.groupValues?.get(1)?.toInt()?.takeIf { it in 5..240 }
    }
}

internal class PlanFields(val day: LocalDate, val title: String, val notes: String, val task: Boolean,
                          val start: Int, val end: Int, val block: WorkBlock? = null, val link: Boolean = false) {
    fun item(id: String, zone: ZoneId): PlanItem {
        val item = PlanItem(day,title,notes,task,start,end,id=id)
        require(item.valid() && (!task || start == -1))
        if (block != null) require(!task && safeLength(day,item.time,zone) == block.minutes)
        return item
    }
}

internal fun safeLength(day: LocalDate, time: PlanTime, zone: ZoneId): Int? {
    val length = time.elapsed(day,zone)
    if (length <= 0 || length != (time.end()-time.start()+1440)%1440) return null
    val start = day.atStartOfDay().plusMinutes(time.start().toLong()).atZone(zone).toInstant()
    val transition = zone.rules.nextTransition(start)
    return length.takeIf { transition == null || transition.instant > start.plusSeconds(length*60L) }
}

internal fun preferredEnd(day: LocalDate, start: Int, minutes: Int, zone: ZoneId): Int? {
    if (start !in 0..1439 || minutes !in 5..240) return null
    val end = (start+minutes)%1440
    return end.takeIf { safeLength(day,PlanTime(start,end),zone) == minutes }
}

// Coordinates are relative to midnight on the selected date. Include adjacent days.
internal data class BusyTime(val id: String, val revision: Long, val from: Int, val until: Int)
internal class Conflicts private constructor(
    private val blockers: List<BusyTime>, val minutes: Int, val alternative: PlanTime?, val uncertain: Boolean
) {
    // Do not expose titles or stable record IDs to the visualization.
    val intervals get() = blockers.map { it.from to it.until }
    fun unchanged(other: Conflicts) = blockers == other.blockers && uncertain == other.uncertain

    companion object {
        fun check(day: LocalDate, time: PlanTime, rows: List<BusyTime>, zone: ZoneId, skipStart: Int?=null): Conflicts {
            if (time.start() < 0 || time.end() < 0) return Conflicts(emptyList(),0,null,false)
            val length = safeLength(day,time,zone) ?: return Conflicts(emptyList(),0,null,true)
            val start = time.start()
            val end = start+length
            val hits = rows.filter { it.from < end && it.until > start }
                .sortedWith(compareBy({ it.from },{ it.id }))
            var covered = start
            var minutes = 0
            for (hit in hits) {
                val right = minOf(end,hit.until)
                minutes += maxOf(0,right-maxOf(covered,hit.from))
                covered = maxOf(covered,right)
            }
            val next = if (hits.isEmpty()) null else (start+15..1440-length step 15).firstOrNull { at ->
                at!=skipStart && (at+length<1440 || day.plusDays(1).year<=2100) &&
                    rows.none { it.from < at+length && it.until > at } &&
                    safeLength(day,PlanTime(at,(at+length)%1440),zone) == length
            }
            return Conflicts(hits,minutes,next?.let { PlanTime(it,(it+length)%1440) },false)
        }
    }
}
