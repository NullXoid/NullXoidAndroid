package com.nullxoid.android.edge.vault

internal val climbSchema = linkedMapOf(
    "climb_rules" to """CREATE TABLE climb_rules(
    action TEXT PRIMARY KEY NOT NULL REFERENCES habit_actions(id) ON DELETE CASCADE,
    kind TEXT NOT NULL CHECK(kind IN ('WIN','HOLD','RESET','OBSERVE'))
)""",
    "climb_outcomes" to """CREATE TABLE climb_outcomes(
    tap TEXT PRIMARY KEY NOT NULL REFERENCES habit_taps(id) ON DELETE CASCADE,
    kind TEXT NOT NULL CHECK(kind IN ('WIN','HOLD','RESET','OBSERVE'))
)""",
    "climb_history" to """CREATE INDEX climb_history ON habit_taps(habit,goal,day,id)""",
    "climb_picks" to """CREATE TABLE climb_picks(
    habit TEXT NOT NULL REFERENCES habits(id) ON DELETE CASCADE,
    goal TEXT NOT NULL CHECK(goal IN ('BUILD','REDUCE','STOP')),
    day INTEGER NOT NULL CHECK(typeof(day)='integer' AND day BETWEEN -25567 AND 47846),
    tap TEXT NOT NULL UNIQUE REFERENCES climb_outcomes(tap) ON DELETE CASCADE,
    PRIMARY KEY(habit,goal,day)
)""",
    "climb_notes" to """CREATE TABLE climb_notes(
    tap TEXT PRIMARY KEY NOT NULL REFERENCES habit_taps(id) ON DELETE CASCADE,
    revision INTEGER NOT NULL CHECK(typeof(revision)='integer' AND revision BETWEEN 1 AND 2147483647),
    body TEXT NOT NULL CHECK(typeof(body)='text' AND instr(body,char(0))=0 AND length(CAST(body AS BLOB)) BETWEEN 1 AND 2048),
    again INTEGER NOT NULL CHECK(again IN (0,1))
)""",
    "climb_stars" to """CREATE TABLE climb_stars(
    tap TEXT PRIMARY KEY NOT NULL REFERENCES climb_outcomes(tap) ON DELETE CASCADE,
    star TEXT NOT NULL UNIQUE REFERENCES stars(id) ON DELETE CASCADE,
    step INTEGER NOT NULL CHECK(step IN (1,7,30,100,365))
)"""
)
