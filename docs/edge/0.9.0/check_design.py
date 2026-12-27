"""Reference contracts against an empty schema 15. Use only synthetic data."""
import sqlite3
import unittest
from datetime import date, datetime
from pathlib import Path
from zoneinfo import ZoneInfo
from move_reference import EPOCH, MAX_DAY, Session, StopMove, clashes, later, preview

SCHEMA = Path(__file__).with_name("baseline-15.sql").read_text(encoding="utf-8")
TODAY = (date(2026, 12, 27) - EPOCH).days
NEXT = TODAY + 1


def contents(db):
    tables = [name for name, in db.execute("SELECT name FROM sqlite_master WHERE type='table'")]
    return {table: list(db.execute('SELECT * FROM "' + table + '" ORDER BY rowid')) for table in tables}


class TestProposal(unittest.TestCase):
    def setUp(self):
        self.db = sqlite3.connect(":memory:", isolation_level=None)
        self.addCleanup(self.db.close)
        self.db.executescript(SCHEMA)
        self.db.executescript(f"""
        INSERT INTO plans VALUES
          ('proof',4,{TODAY},'Print the proof','Keep margins',0,600,645,0),
          ('errand',2,{TODAY},'Pick up envelopes','',1,-1,1050,0),
          ('ink',1,{NEXT},'Mix ink','',0,630,660,0),
          ('done',1,{NEXT},'Sketch','',0,660,690,1);
        INSERT INTO entries VALUES('e','One private line',1);
        INSERT INTO journal VALUES('e','Studio',1,1,0);
        INSERT INTO org_sets VALUES('v','e',1,NULL,'','PLAN','SAVED',1,1,1,0,1);
        INSERT INTO org_cards VALUES('v',1,NULL,0,3,'WORDS','STATED','EXCERPT',NULL,'KEEP');
        INSERT INTO plan_origins VALUES('proof','e',NULL,'v',1);
        INSERT INTO plan_first VALUES('proof');
        INSERT INTO session_details VALUES('proof',NULL,'','Trim paper',0);
        INSERT INTO activity_work VALUES('proof','errand',0);
        INSERT INTO chats VALUES(1,'chat','Keep draft',1);
        INSERT INTO messages VALUES(1,'chat','user','Use 45 minutes');
        INSERT INTO memory_state VALUES(1,1,1);
        INSERT INTO memories VALUES('m',1,'work_block','45 minutes','PREFERENCES','chat',1,1,1,NULL);
        INSERT INTO plan_origins VALUES('errand',NULL,1,NULL,NULL);
        INSERT INTO linked_blocks VALUES('errand','m',1);
        INSERT INTO drafts VALUES(1,'Independent draft');
        """)
        self.s = Session(self.db, "proof", 4)

    def tearDown(self):
        self.assertFalse(self.db.in_transaction)
        self.assertEqual(self.db.execute("PRAGMA foreign_key_check").fetchall(), [])
        self.assertEqual(self.db.execute("PRAGMA user_version").fetchone(), (15,))

    def block(self, reason, fn):
        before = contents(self.db)
        with self.assertRaisesRegex(StopMove, reason):
            fn()
        self.assertEqual(contents(self.db), before)

    def test_review_then_move_only_four_columns(self):
        before = contents(self.db)
        a = self.s.review(NEXT)
        self.assertEqual((a.overlap, later(self.db, a)), (15, 660))
        b = self.s.review(NEXT, 660)
        self.assertEqual(b.overlap, 0)
        self.assertEqual(before, contents(self.db))
        self.s.save(b)
        before["plans"][0] = ("proof",5,NEXT,"Print the proof","Keep margins",0,660,705,0)
        self.assertEqual(before, contents(self.db))
        self.block("invalid ticket", lambda: self.s.save(b))

    def test_overlap_requires_this_approval(self):
        review = self.s.review(NEXT)
        self.block("confirm overlap", lambda: self.s.save(review))
        self.s.save(review, accepted=True)
        self.assertEqual(self.db.execute("SELECT day FROM plans WHERE id='proof'").fetchone()[0], NEXT)

    def test_old_ticket_and_equal_copy_invalid(self):
        from dataclasses import replace
        first = self.s.review(NEXT)
        self.s.edit()
        self.block("invalid ticket", lambda: self.s.save(first, True))
        second = self.s.review(NEXT)
        self.block("invalid ticket", lambda: self.s.save(replace(second), True))
        self.block("invalid ticket", lambda: self.s.save(first, True))

    def test_blocker_revision_change_even_when_minutes_match(self):
        a = self.s.review(NEXT)
        self.db.execute("UPDATE plans SET revision=2 WHERE id='ink'")
        self.block("review changed", lambda: self.s.save(a, True))

    def test_new_blocker_in_formerly_clear_slot(self):
        a = self.s.review(NEXT, 660)
        self.db.execute("UPDATE plans SET done=0,revision=2 WHERE id='done'")
        self.block("review changed", lambda: self.s.save(a))

    def test_stale_item(self):
        a = self.s.review(NEXT, 660)
        self.db.execute("UPDATE plans SET revision=5,title='Changed' WHERE id='proof'")
        self.block("stale item", lambda: self.s.save(a))

    def test_fence_rolls_back_after_sql_and_ticket_is_spent(self):
        a = self.s.review(NEXT, 660)
        def revoked():
            self.assertEqual(self.db.execute("SELECT revision FROM plans WHERE id='proof'").fetchone(), (5,))
            return False
        self.block("expired", lambda: self.s.save(a, still_active=revoked))
        self.block("invalid ticket", lambda: self.s.save(a))

    def test_unlink_while_reviewing_cannot_recreate_origin(self):
        a = self.s.review(NEXT, 660)
        self.db.execute("DELETE FROM plan_origins WHERE plan='proof'")
        self.s.save(a)
        self.assertIsNone(self.db.execute("SELECT 1 FROM plan_origins WHERE plan='proof'").fetchone())

    def test_task_deadline_and_work_link(self):
        task = Session(self.db, "errand", 2)
        self.block("date only", lambda: task.review(NEXT, 510))
        before = contents(self.db)
        a = task.review(NEXT)
        self.assertEqual((a.after, a.overlap), ((NEXT, -1, 1050), 0))
        task.save(a)
        before["plans"][1] = ("errand",3,NEXT,"Pick up envelopes","",1,-1,1050,0)
        self.assertEqual(before, contents(self.db))

    def test_partial_untimed_and_completed(self):
        for a, b in ((-1, 620), (580, -1), (-1, -1)):
            self.db.execute("UPDATE plans SET starts=?,ends=? WHERE id='proof'", (a, b))
            self.assertEqual(self.s.review(NEXT).after, (NEXT, a, b))
            self.block("date only", lambda: self.s.review(NEXT, 900))
        self.block("stale item", lambda: preview(self.db, "done", 1, TODAY))

    def test_capacity_counts_all_other_rows(self):
        a = self.s.review(NEXT, 660)
        self.db.executemany("INSERT INTO plans VALUES(?,1,?,'Other','',1,-1,-1,1)",
                            [(str(i), NEXT) for i in range(98)])
        self.block("day full", lambda: self.s.save(a))
        self.db.execute("DELETE FROM plans WHERE id='0'")
        self.assertEqual(preview(self.db, "proof", 4, NEXT, 660).overlap, 0)

    def test_self_exclusion_and_no_op(self):
        self.block("unchanged", lambda: self.s.review(TODAY))
        self.assertEqual(self.s.review(TODAY, 615).overlap, 0)

    def test_paused_timer_after_preview_and_task_guard(self):
        a = self.s.review(NEXT, 660)
        self.db.execute("INSERT INTO session_timer VALUES(1,'t','Proof',?,NULL,'errand','proof',20,-1,1)", (TODAY,))
        self.block("timer", lambda: self.s.save(a))
        self.db.execute("UPDATE session_timer SET since_tick=1")
        self.block("timer", lambda: preview(self.db, "errand", 2, NEXT))

    def test_routine_skip_is_untouched(self):
        self.db.execute("INSERT INTO routines VALUES('r',1,'Studio',?,3,0,-1,-1,NULL,NULL,'',0)", (TODAY,))
        self.db.execute("INSERT INTO routine_skips VALUES('r',?)", (NEXT,))
        self.db.execute("UPDATE session_details SET routine='r' WHERE activity='proof'")
        self.block("routine", lambda: self.s.review(NEXT))

    def test_midnight_both_sides_and_no_later_slot(self):
        self.db.execute("UPDATE plans SET day=?,starts=1410,ends=15 WHERE id='ink'", (TODAY,))
        self.assertEqual(self.s.review(NEXT, 0).overlap, 15)
        self.db.execute("UPDATE plans SET day=?,starts=0,ends=30 WHERE id='ink'", (NEXT+1,))
        a = self.s.review(NEXT, 1425)
        self.assertEqual((a.after[2], a.overlap, later(self.db, a)), (30, 30, None))
        self.block("range", lambda: self.s.review(MAX_DAY, 1425))

    def test_touching_and_nested_spans(self):
        spans = [(580,600,"a",1),(610,635,"b",1),(615,620,"c",1),(630,660,"d",1),(645,670,"e",1)]
        blockers, minutes = clashes(spans, 600, 645)
        self.assertEqual((len(blockers), minutes), (3, 35))

    def test_gap_fold_and_crossing(self):
        for month, day, minute in [(3,8,135), (11,1,75), (3,8,105), (11,1,30)]:
            target = (date(2026,month,day)-EPOCH).days
            self.block("clock change", lambda: self.s.review(target, minute))
        self.assertEqual(self.s.review(target, 600).after[2], 645)

    def test_universe_uses_star_milliseconds_and_deletes_with_source(self):
        zone = ZoneInfo("America/New_York")
        bounds = [int(datetime(2026,3,n,tzinfo=zone).timestamp()*1000) for n in (8,9)]
        self.assertEqual(bounds[1]-bounds[0], 23*3600*1000)
        self.db.execute("INSERT INTO stars VALUES('s','e','First proof',?,'')", (bounds[1]-1,))
        sql = """SELECT s.id,s.entry,s.day,s.title FROM stars s JOIN journal j ON j.entry=s.entry
                 WHERE s.day>=? AND s.day<? ORDER BY s.day,s.entry LIMIT 33"""
        before = contents(self.db)
        self.assertEqual(self.db.execute(sql, bounds).fetchall(), [('s','e',bounds[1]-1,'First proof')])
        self.assertEqual(self.db.execute(sql, [TODAY,NEXT]).fetchall(), [])
        self.assertEqual(before, contents(self.db))
        self.db.execute("DELETE FROM entries WHERE id='e'")
        self.assertEqual(self.db.execute(sql,bounds).fetchall(), [])
        self.assertEqual(self.db.execute("SELECT count(*) FROM plans").fetchone(), (4,))

    def test_universe_same_day_pagination_and_exclusive_boundary(self):
        zone = ZoneInfo("America/New_York")
        start, stop = [int(datetime(2026, month, 1, tzinfo=zone).timestamp()*1000) for month in (11,12)]
        self.assertEqual(stop-start, (30*24+1)*3600000)
        for n in range(69):
            entry = f"journal-{n:02d}"
            self.db.execute("INSERT INTO entries VALUES(?,'Fictional',1)", (entry,))
            self.db.execute("INSERT INTO journal VALUES(?,'Private',1,1,0)", (entry,))
            self.db.execute("INSERT INTO stars VALUES(?,?,'Same title',?,'')",
                            (f"s-{n}", entry, start if n < 68 else stop))
        select = """SELECT s.id,s.entry,s.day,s.title FROM stars s JOIN journal j ON j.entry=s.entry
                    WHERE s.day>=? AND s.day<? """
        order = " ORDER BY s.day,s.entry LIMIT 33"
        args = [start, stop]
        plan = self.db.execute("EXPLAIN QUERY PLAN "+select+order,args).fetchall()
        self.assertIn("stars_day", str(plan))
        seen = []
        while True:
            clause = "" if not seen else " AND (s.day,s.entry) > (?,?)"
            page = self.db.execute(select+clause+order,args).fetchall()
            seen.extend(row[1] for row in page[:32])
            if len(page) <= 32:
                break
            args = [start,stop,page[31][2],page[31][1]]
        self.assertEqual(seen,[f"journal-{n:02d}" for n in range(68)])

    def test_vault_capacity_move_at_20000_without_inserting(self):
        with self.db:
            self.db.execute("BEGIN")
            self.db.executemany("INSERT INTO plans VALUES(?,1,?,'Other','',1,-1,-1,0)",
                                [(str(i), NEXT+1+i//100) for i in range(19996)])
        self.s.save(self.s.review(NEXT,660))
        self.assertEqual(self.db.execute("SELECT count(*) FROM plans").fetchone(), (20000,))

    def test_journal_connection_survives_a_move_then_source_deletion_detaches(self):
        self.s.save(self.s.review(NEXT,660))
        self.assertEqual(self.db.execute("""SELECT p.day,p.id FROM plans p JOIN plan_origins o ON o.plan=p.id
                                           WHERE o.entry='e'""").fetchall(), [(NEXT,"proof")])
        self.db.execute("DELETE FROM entries WHERE id='e'")
        self.assertIsNone(self.db.execute("SELECT 1 FROM plan_origins WHERE plan='proof'").fetchone())
        self.assertEqual(self.db.execute("SELECT day FROM plans WHERE id='proof'").fetchone(), (NEXT,))


if __name__ == "__main__":
    unittest.main(verbosity=2)
