package com.nullxoid.android.edge.vault

import java.util.TreeMap

/**
 * Owned by one OpenVault under VaultStore's monitor. No note text or labels.
 * A value includes the entire prefix through its key, even on a day without taps.
 * Invalidation is safe on rollback. Never publish a transactional projection.
 */
internal class ClimbCheckpoints {
    private val series=object : LinkedHashMap<Pair<String,HabitGoal>,TreeMap<Long,Progress>>(8,0.75f,true) {
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<Pair<String,HabitGoal>,TreeMap<Long,Progress>>) =
            size>8
    }

    fun nearest(habit:String,goal:HabitGoal,through:Long):Map.Entry<Long,Progress>? =
        series[habit to goal]?.floorEntry(through)

    fun save(habit:String,goal:HabitGoal,day:Long,progress:Progress) {
        val entries=series.getOrPut(habit to goal){TreeMap()}
        entries[day]=progress
        if(entries.size>1024)entries.pollFirstEntry()
    }

    fun invalidate(change:ClimbMove) {
        series[change.habit to HabitGoal.valueOf(change.goal)]?.tailMap(change.day,true)?.clear()
    }

    fun clear()=series.clear()
}
