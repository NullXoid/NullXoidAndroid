"""Host-only migration rehearsal. All data is fictional and held in ordinary in-memory SQLite."""
import sqlite3
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
FIXTURE = HERE / "baseline-15.sql"
if not FIXTURE.is_file():
    FIXTURE = HERE.parent / "0.9.0" / "baseline-15.sql"
BASE = FIXTURE.read_text(encoding="utf8")
DDL = [s.strip() for s in "\n".join(line for line in
       (HERE / "proposal-16.sql").read_text(encoding="utf8").splitlines()
       if not line.startswith("--")).split(";") if s.strip()]


def empty():
    db = sqlite3.connect(":memory:")
    db.executescript(BASE)
    db.execute("PRAGMA trusted_schema=OFF")
    return db


def schema(db):
    return dict(db.execute("SELECT name,sql FROM sqlite_master WHERE substr(name,1,7)<>'sqlite_'"))


def version(db):
    return db.execute("PRAGMA user_version").fetchone()[0]


def validate(db):
    # Cross-table checks complement FK and CHECK constraints on authenticated restore.
    bad = [
        "SELECT 1 FROM pragma_foreign_key_check",
        """SELECT 1 FROM climb_rules r JOIN habit_actions a ON a.id=r.action
           JOIN habits h ON h.id=a.habit WHERE a.visible<>1 OR (h.goal='MONITOR')<>(r.kind='OBSERVE')""",
        """SELECT 1 FROM climb_outcomes o JOIN habit_taps t ON t.id=o.tap
           WHERE (t.goal='MONITOR')<>(o.kind='OBSERVE')""",
        """SELECT 1 FROM climb_picks p JOIN habit_taps t ON p.tap=t.id
           JOIN climb_outcomes o ON p.tap=o.tap
           WHERE p.habit<>t.habit OR p.goal<>t.goal OR p.day<>t.day OR o.kind NOT IN ('WIN','RESET')
           OR NOT EXISTS(SELECT 1 FROM habit_taps b JOIN climb_outcomes k ON k.tap=b.id
             WHERE b.habit=p.habit AND b.goal=p.goal AND b.day=p.day
               AND k.kind IN ('WIN','RESET') AND k.kind<>o.kind)""",
        """SELECT 1 FROM climb_stars s JOIN climb_outcomes o ON s.tap=o.tap
           WHERE o.kind NOT IN ('WIN','OBSERVE')""",
        """SELECT 1 WHERE (SELECT count(*) FROM climb_notes)>10000
           OR (SELECT count(*) FROM climb_stars)>1280""",
        """SELECT 1 FROM climb_stars s JOIN habit_taps t ON s.tap=t.id
           GROUP BY t.habit,t.goal,s.step HAVING count(*)>1"""
    ]
    for sql in bad:
        if db.execute(sql).fetchone():
            raise ValueError("Invalid climb references or limits")


def migrate(db, stop=False):
    reference = empty()
    old = schema(reference)
    if len(old) != 64 or version(db) != 15 or schema(db) != old or db.in_transaction:
        raise ValueError("Expected the unmodified version 15 fixture")
    for sql in DDL:
        reference.execute(sql)
    db.execute("BEGIN IMMEDIATE")
    with db:
        for sql in DDL:
            db.execute(sql)
        if schema(db) != schema(reference) or len(schema(db)) != 70:
            raise ValueError("Incomplete proposal")
        validate(db)
        db.execute("PRAGMA user_version=16")
        if stop:
            raise InterruptedError("simulated cancellation before commit")
    reference.close()


class Proposal(unittest.TestCase):
    def setUp(self):
        self.db = empty()
        self.addCleanup(self.db.close)
        self.run_sql = self.db.execute
        self.run_sql("INSERT INTO habits VALUES ('h',1,'Sample','STOP')")
        self.db.executemany("INSERT INTO habit_actions VALUES (?,'h',?,1,?)",
                            [('a', 'Wait', 0), ('b', 'Notice', 1), ('c', 'I did it', 2)])
        self.tap('old', 99, None, 'retired')
        self.run_sql("INSERT INTO entries VALUES ('e','Fixture',0)")
        self.run_sql("INSERT INTO journal VALUES ('e','Sample',0,1,0)")
        self.run_sql("INSERT INTO stars VALUES ('s','e','Chapter',0,'')")
        self.db.commit()

    def tap(self, key, day, kind, action='a'):
        self.run_sql("INSERT INTO habit_taps VALUES (?,'h',?,'I did it','STOP',?,0,NULL,0)",
                     (key, action, day))
        if kind:
            self.run_sql("INSERT INTO climb_outcomes VALUES (?,?)", (key, kind))

    def linked(self):
        migrate(self.db)
        self.tap('w', 100, 'WIN')
        self.run_sql("INSERT INTO climb_stars VALUES ('w','s',1)")
        self.run_sql("INSERT INTO climb_notes VALUES ('w',1,'Short walk',0)")
        validate(self.db)
        self.db.commit()

    def test_upgrade_no_history_or_grant_rewrite(self):
        records = self.run_sql("SELECT * FROM habit_taps").fetchall()
        migrate(self.db)
        self.assertEqual(version(self.db), 16)
        self.assertEqual(self.run_sql("SELECT * FROM habit_taps").fetchall(), records)
        for table in ['climb_rules','climb_outcomes','climb_picks','climb_stars','climb_notes','grants']:
            self.assertIsNone(self.run_sql("SELECT 1 FROM " + table).fetchone())
        self.assertEqual(self.run_sql("SELECT recall FROM journal").fetchone(), (0,))
        with self.assertRaises(ValueError):
            migrate(self.db)

    def test_rollback_including_version(self):
        old = schema(self.db)
        with self.assertRaises(InterruptedError):
            migrate(self.db, stop=True)
        self.assertEqual((version(self.db), schema(self.db)), (15, old))
        migrate(self.db)

    def test_reject_schema_drift(self):
        self.run_sql("CREATE TABLE unknown(id)")
        with self.assertRaises(ValueError):
            migrate(self.db)

    def test_picks_need_the_same_day_and_opposite_events(self):
        migrate(self.db)
        self.tap('w',100,'WIN')
        self.run_sql("INSERT INTO climb_picks VALUES ('h','STOP',100,'w')")
        with self.assertRaises(ValueError):
            validate(self.db)
        self.tap('r',101,'RESET')
        with self.assertRaises(ValueError):
            validate(self.db)
        self.run_sql("UPDATE habit_taps SET day=100 WHERE id='r'")
        validate(self.db)
        self.run_sql("UPDATE habit_taps SET day=101 WHERE id='w'")
        with self.assertRaises(ValueError):
            validate(self.db)

    def test_rebuild_actions_preserves_outcomes_but_requires_explicit_rule_restore(self):
        self.linked()
        self.run_sql("INSERT INTO climb_rules VALUES ('a','WIN')")
        self.run_sql("DELETE FROM habit_actions WHERE habit='h'")
        self.run_sql("INSERT INTO habit_actions VALUES ('a','h','Wait',1,2)")
        self.assertIsNone(self.run_sql("SELECT 1 FROM climb_rules").fetchone())
        self.assertEqual(self.run_sql("SELECT kind FROM climb_outcomes").fetchall(), [('WIN',)])

    def test_deleting_tap_removes_its_note_and_link_only(self):
        self.linked()
        self.run_sql("DELETE FROM habit_taps WHERE id='w'")
        validate(self.db)
        for table in ['climb_outcomes','climb_stars','climb_notes']:
            self.assertIsNone(self.run_sql("SELECT 1 FROM " + table).fetchone())
        self.assertEqual(self.run_sql("SELECT id FROM stars").fetchone(), ('s',))
        self.assertEqual(self.run_sql("SELECT recall FROM journal").fetchone(), (0,))

    def test_deleting_journal_does_not_erase_history_or_relink_replacement(self):
        self.linked()
        self.run_sql("DELETE FROM entries WHERE id='e'")
        self.run_sql("INSERT INTO entries VALUES ('e','Fixture',0)")
        self.run_sql("INSERT INTO stars VALUES ('s2','e','Chapter',0,'')")
        self.assertIsNone(self.run_sql("SELECT 1 FROM climb_stars").fetchone())
        self.assertEqual(self.run_sql("SELECT tap FROM climb_notes").fetchall(), [('w',)])
        self.assertEqual(self.run_sql("SELECT id FROM habit_taps ORDER BY id").fetchall(), [('old',),('w',)])

    def test_invalid_notes_and_actions(self):
        self.linked()
        for value in ["", "\0", "☀"*683]:
            with self.assertRaises(sqlite3.IntegrityError):
                self.run_sql("UPDATE climb_notes SET body=?", (value,))
        self.run_sql("INSERT INTO climb_rules VALUES ('a','OBSERVE')")
        with self.assertRaises(ValueError):
            validate(self.db)

    def test_cancelled_combined_save(self):
        migrate(self.db)
        with self.assertRaises(sqlite3.IntegrityError), self.db:
            self.tap('x',100,'WIN')
            self.run_sql("INSERT INTO climb_notes VALUES ('x',1,'',0)")
        self.assertIsNone(self.run_sql("SELECT id FROM habit_taps WHERE id='x'").fetchone())

    def test_unlink_and_revoke_preserve_journal_and_history(self):
        self.linked()
        self.run_sql("DELETE FROM climb_stars WHERE tap='w'")
        self.run_sql("UPDATE climb_notes SET again=1,revision=revision+1 WHERE tap='w' AND revision=1")
        self.run_sql("UPDATE climb_notes SET again=0,revision=revision+1 WHERE tap='w' AND revision=2")
        stale = self.run_sql("UPDATE climb_notes SET again=1 WHERE tap='w' AND revision=1")
        self.assertEqual(stale.rowcount, 0)
        self.assertEqual(self.run_sql("SELECT again,revision FROM climb_notes").fetchall(), [(0,3)])
        self.assertEqual(self.run_sql("SELECT id FROM stars").fetchall(), [('s',)])
        self.assertEqual(self.run_sql("SELECT recall FROM journal").fetchall(), [(0,)])
        self.assertIsNone(self.run_sql("SELECT 1 FROM grants").fetchone())
        validate(self.db)

    def test_habit_deletion_cascades_without_deleting_journal(self):
        self.linked()
        self.tap('r',100,'RESET')
        self.run_sql("INSERT INTO climb_picks VALUES ('h','STOP',100,'w')")
        self.run_sql("INSERT INTO climb_rules VALUES ('a','WIN')")
        validate(self.db)
        self.run_sql("DELETE FROM habits WHERE id='h'")
        validate(self.db)
        for table in ['climb_rules','climb_outcomes','climb_picks','climb_stars','climb_notes','habit_taps']:
            self.assertIsNone(self.run_sql('SELECT 1 FROM ' + table).fetchone())
        self.assertEqual(self.run_sql("SELECT id FROM stars").fetchone(), ('s',))

    def test_staged_copy_and_ordered_read(self):
        self.linked()
        restored = sqlite3.connect(":memory:")
        self.addCleanup(restored.close)
        self.db.backup(restored)
        restored.execute("PRAGMA foreign_keys=ON")
        self.assertEqual((version(restored), schema(restored)), (16, schema(self.db)))
        validate(restored)
        sql = """SELECT t.day,t.id,o.kind FROM habit_taps t
            LEFT JOIN climb_outcomes o ON o.tap=t.id
            WHERE t.habit=? AND t.goal=? AND t.day<=? ORDER BY t.day,t.id"""
        args = ('h','STOP',100)
        self.assertEqual(restored.execute(sql,args).fetchall(), [(99,'old',None),(100,'w','WIN')])
        plan = ' '.join(r[-1] for r in restored.execute('EXPLAIN QUERY PLAN '+sql,args))
        self.assertIn('climb_history',plan)
        self.assertNotIn('TEMP B-TREE',plan)


if __name__ == "__main__":
    unittest.main(verbosity=2)
