package com.nullxoid.android.edge.vault

/** Closed, content-free choices. Never put an ID, date, text, action or route stack here. */
internal enum class ReturnArea(val label:String) {
    HABITS("Habits"), ROUTINES("Routines"), JOURNAL("Journal"),
    UNIVERSE("Personal Universe"), DISCUSS("Discuss"), MEMORY("Memory");

    fun permitted(covered:Boolean) = !covered || (this!=HABITS && this!=ROUTINES)
}

// Identity is the one-use token. A second interruption must not renew an offer.
internal class ReturnOffer(val area:ReturnArea,val expires:Long) {
    fun valid(now:Long, covered:Boolean) = now in (expires-LIFETIME) until expires && area.permitted(covered)
    companion object { const val LIFETIME=300_000L }
}

/** Main-thread only. Independent of auth, deadlines, saved state and the lifetime of any activity. */
internal class ReturnWindow {
    private var task:Int?=null
    private var pending:ReturnOffer?=null
    private var owner:Any?=null
    private var area:ReturnArea?=null

    fun task(id:Int):Boolean {
        val replaced=task!=id
        if(replaced)clear()
        task=id
        return replaced
    }
    fun surface(token:Any, section:ReturnArea) { owner=token; area=section }
    fun detach(token:Any) { if(owner===token){ owner=null; area=null } }
    fun clear() { pending=null; owner=null; area=null }
    fun interrupt(now:Long, enabled:Boolean, covered:Boolean, wasOpen:Boolean, blocked:Boolean) {
        val choice=area
        owner=null
        area=null
        pending=when {
            !enabled || blocked || task==null -> null
            !wasOpen -> pending?.takeIf { it.valid(now,covered) }
            choice==null || !choice.permitted(covered) -> null
            else -> ReturnOffer(choice,now+ReturnOffer.LIFETIME)
        }
    }
    fun take(now:Long, eligible:Boolean, covered:Boolean):ReturnOffer? {
        val result=pending
        pending=null
        return result?.takeIf { eligible && it.valid(now,covered) }
    }
    fun expire(now:Long) { if(pending?.let{now>=it.expires}==true)pending=null }
    val deadline get()=pending?.expires
}
