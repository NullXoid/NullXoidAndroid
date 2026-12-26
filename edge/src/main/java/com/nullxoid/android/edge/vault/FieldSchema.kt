package com.nullxoid.android.edge.vault

// Additive only. Keep the version-13 SQL unchanged for exact archive validation.
internal val fieldSchema = linkedMapOf(
    "timer_context" to """CREATE TABLE timer_context(
        slot INTEGER PRIMARY KEY REFERENCES session_timer(slot) ON DELETE CASCADE CHECK(slot=1),
        started INTEGER NOT NULL CHECK(started>=0),boot INTEGER NOT NULL CHECK(boot>=-1),
        uncertain INTEGER NOT NULL CHECK(uncertain IN (0,1)))""",
    "solar_place" to """CREATE TABLE solar_place(
        slot INTEGER PRIMARY KEY CHECK(slot=1),latitude REAL NOT NULL CHECK(latitude BETWEEN -90 AND 90),
        longitude REAL NOT NULL CHECK(longitude BETWEEN -180 AND 180),zone TEXT NOT NULL,
        twilight INTEGER NOT NULL CHECK(twilight IN (6,12,18)))""",
    "routine_sun" to """CREATE TABLE routine_sun(
        routine TEXT PRIMARY KEY NOT NULL REFERENCES routines(id) ON DELETE CASCADE,
        event TEXT NOT NULL CHECK(event IN ('DAWN','RISE','SET','DUSK')),
        minutes INTEGER NOT NULL CHECK(minutes BETWEEN -720 AND 720))""",
    "plan_first" to """CREATE TABLE plan_first(
        plan TEXT PRIMARY KEY NOT NULL REFERENCES plans(id) ON DELETE CASCADE)"""
)
