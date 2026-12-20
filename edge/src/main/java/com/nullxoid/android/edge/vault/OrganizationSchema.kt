package com.nullxoid.android.edge.vault

internal val organizationSchema = linkedMapOf(
    "org_sets" to """CREATE TABLE org_sets(
  id TEXT PRIMARY KEY NOT NULL CHECK(length(id) BETWEEN 1 AND 64),
  entry TEXT REFERENCES entries(id) ON DELETE CASCADE,
  entry_revision INTEGER,
  chat TEXT REFERENCES chats(conversation_id) ON DELETE CASCADE,
  selection TEXT NOT NULL CHECK(length(selection) <= 239),
  mode TEXT NOT NULL CHECK(mode IN ('GROUP','SUMMARY','PLAN','REWRITE')),
  slot TEXT NOT NULL CHECK(slot IN ('DRAFT','SAVED')),
  version INTEGER NOT NULL CHECK(version BETWEEN 1 AND 2147483647),
  segmenter INTEGER NOT NULL CHECK(segmenter = 1),
  total INTEGER NOT NULL CHECK(total BETWEEN 1 AND 1024),
  fallback INTEGER NOT NULL CHECK(fallback BETWEEN 0 AND total),
  created_ms INTEGER NOT NULL CHECK(created_ms > 0),
  CHECK((entry IS NOT NULL AND entry_revision IS NOT NULL AND entry_revision > 0
           AND chat IS NULL AND selection = '') OR
        (entry IS NULL AND entry_revision IS NULL AND chat IS NOT NULL AND length(selection) > 0))
)""",
    "org_one_entry" to """CREATE UNIQUE INDEX org_one_entry ON org_sets(entry,mode,slot) WHERE entry IS NOT NULL""",
    "org_one_chat" to """CREATE UNIQUE INDEX org_one_chat ON org_sets(chat,selection,mode,slot) WHERE chat IS NOT NULL""",
    "org_writers" to """CREATE TABLE org_writers(
  set_id TEXT NOT NULL REFERENCES org_sets(id) ON DELETE CASCADE,
  ordinal INTEGER NOT NULL CHECK(ordinal BETWEEN 1 AND 12),
  message INTEGER NOT NULL REFERENCES messages(sequence) ON DELETE RESTRICT,
  PRIMARY KEY(set_id,ordinal),
  UNIQUE(set_id,message)
)""",
    "org_writer_lookup" to """CREATE INDEX org_writer_lookup ON org_writers(message)""",
    "org_cards" to """CREATE TABLE org_cards(
  set_id TEXT NOT NULL REFERENCES org_sets(id) ON DELETE CASCADE,
  ordinal INTEGER NOT NULL CHECK(ordinal BETWEEN 1 AND 1024),
  writer_ordinal INTEGER CHECK(writer_ordinal BETWEEN 1 AND 12),
  start16 INTEGER NOT NULL CHECK(start16 >= 0),
  end16 INTEGER NOT NULL CHECK(end16 > start16 AND end16 <= 65536),
  label TEXT NOT NULL CHECK(label IN
    ('WORDS','STATEMENT','IDEA','GOAL','PROJECT','DECISION','QUESTION','CONCERN','STEP','REPORTED')),
  stance TEXT NOT NULL CHECK(stance IN ('STATED','TENTATIVE','ASKED','UNCLEAR')),
  origin TEXT NOT NULL CHECK(origin IN ('EXCERPT','SUGGESTION','EDIT')),
  wording TEXT,
  choice TEXT NOT NULL CHECK(choice IN ('REVIEW','KEEP','SKIP')),
  PRIMARY KEY(set_id,ordinal),
  FOREIGN KEY(set_id,writer_ordinal) REFERENCES org_writers(set_id,ordinal) ON DELETE CASCADE,
  CHECK((origin='EXCERPT' AND wording IS NULL) OR
        (origin IN ('SUGGESTION','EDIT') AND wording IS NOT NULL
         AND length(CAST(wording AS BLOB)) BETWEEN 1 AND 4096)),
  CHECK(label NOT IN ('DECISION','REPORTED') OR stance='STATED')
)"""
)
