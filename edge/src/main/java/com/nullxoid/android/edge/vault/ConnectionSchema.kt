package com.nullxoid.android.edge.vault

// All identifiers reference stable vault records. No connection confers a journal or model grant.
internal val connectionSchema = linkedMapOf(
    "habits" to """CREATE TABLE habits(id TEXT PRIMARY KEY NOT NULL,revision INTEGER NOT NULL,
        title TEXT NOT NULL,goal TEXT NOT NULL)""",
    "habit_actions" to """CREATE TABLE habit_actions(id TEXT PRIMARY KEY NOT NULL,
        habit TEXT NOT NULL REFERENCES habits(id) ON DELETE CASCADE,label TEXT NOT NULL,
        visible INTEGER NOT NULL CHECK(visible IN (0,1)),position INTEGER NOT NULL CHECK(position BETWEEN 0 AND 2),
        UNIQUE(habit,position))""",
    "routines" to """CREATE TABLE routines(id TEXT PRIMARY KEY NOT NULL,revision INTEGER NOT NULL,
        title TEXT NOT NULL,first_day INTEGER NOT NULL,target INTEGER NOT NULL CHECK(target BETWEEN 1 AND 14),
        mask INTEGER NOT NULL CHECK(mask BETWEEN 0 AND 127),starts INTEGER NOT NULL,ends INTEGER NOT NULL,
        task TEXT REFERENCES plans(id) ON DELETE SET NULL,suggestion TEXT REFERENCES habit_actions(id) ON DELETE SET NULL,
        steps TEXT NOT NULL,paused INTEGER NOT NULL CHECK(paused IN (0,1)))""",
    "routine_schedules" to """CREATE TABLE routine_schedules(routine TEXT NOT NULL REFERENCES routines(id) ON DELETE CASCADE,
        since_day INTEGER NOT NULL,target INTEGER NOT NULL CHECK(target BETWEEN 1 AND 14),
        mask INTEGER NOT NULL CHECK(mask BETWEEN 0 AND 127),PRIMARY KEY(routine,since_day))""",
    "routine_skips" to """CREATE TABLE routine_skips(routine TEXT NOT NULL REFERENCES routines(id) ON DELETE CASCADE,
        day INTEGER NOT NULL,PRIMARY KEY(routine,day))""",
    "session_details" to """CREATE TABLE session_details(activity TEXT PRIMARY KEY NOT NULL REFERENCES plans(id) ON DELETE CASCADE,
        routine TEXT REFERENCES routines(id) ON DELETE SET NULL,cue TEXT NOT NULL,
        steps TEXT NOT NULL,checked INTEGER NOT NULL CHECK(checked BETWEEN 0 AND 255))""",
    "sessions_by_routine" to "CREATE INDEX sessions_by_routine ON session_details(routine,activity)",
    // Retired actions retain their ID and exact label at the time of the tap.
    "habit_taps" to """CREATE TABLE habit_taps(id TEXT PRIMARY KEY NOT NULL,habit TEXT NOT NULL REFERENCES habits(id) ON DELETE CASCADE,
        action TEXT NOT NULL,label TEXT NOT NULL,goal TEXT NOT NULL,day INTEGER NOT NULL,stamp INTEGER NOT NULL,
        activity TEXT REFERENCES plans(id) ON DELETE SET NULL,from_session INTEGER NOT NULL CHECK(from_session IN (0,1)))""",
    "taps_by_day" to "CREATE INDEX taps_by_day ON habit_taps(day,habit,action)",
    "taps_by_activity" to "CREATE INDEX taps_by_activity ON habit_taps(activity)",
    "session_timer" to """CREATE TABLE session_timer(slot INTEGER PRIMARY KEY CHECK(slot=1),
        id TEXT NOT NULL,title TEXT NOT NULL,day INTEGER NOT NULL,routine TEXT REFERENCES routines(id) ON DELETE SET NULL,
        task TEXT REFERENCES plans(id) ON DELETE SET NULL,source TEXT REFERENCES plans(id) ON DELETE SET NULL,
        accumulated INTEGER NOT NULL CHECK(accumulated BETWEEN 0 AND 86400000),
        since_tick INTEGER NOT NULL,wall INTEGER NOT NULL)"""
)
