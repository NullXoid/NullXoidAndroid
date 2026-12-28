"""Host SQLite checks for the SQL embedded in the Android planner.
Android instrumentation separately exercises the application, SQLCipher and the vault.
"""
from pathlib import Path
from datetime import date
import hashlib,re,sqlite3,tempfile
root=Path(__file__).resolve().parents[1] / "src/main/java/com/nullxoid/android/edge/vault"
source=lambda name:(root/(name+'.kt')).read_text(encoding='utf-8')
pl=source('Planner')
cs=source('ConnectionSchema')
co=source('Connections')
ep=lambda d:(d-date(1970,1,1)).days
before=str(ep(date(1900,1,1)))
after=str(ep(date(2100,12,31)))
def expand(sql):
    return sql.replace('$PLAN_COLUMNS',cols).replace('$early',before).replace('$late',after).replace('${LocalDate.of(1900,1,1).toEpochDay()}',before).replace('${LocalDate.of(2100,12,31).toEpochDay()}',after)
cols=re.search('val PLAN_COLUMNS = """(.*?)"""',pl,re.S)[1]
stmts=[m[0] or m[1] for m in re.findall(' to (?:"""(CREATE .*?)"""|"(CREATE [^"]+)")',pl+'\n'+cs,re.S)]
assert len(stmts)==16,len(stmts)

# Hash the 42 CREATE statements in source order, as extracted from the pinned build 19
# commit d535f4a8bb1dcbe258232f816d6de1842372b8d2. This is a DDL/row preservation
# check. The Android fixture separately runs VaultStore.open, SQLCipher and recovery.
def seed_schema12(db):
    files=('VaultStore','JournalData','JournalIndex','Planner','MemoryData','OrganizationSchema')
    old='\n'.join(source(name).split('internal val activitySchema')[0] for name in files)
    ddl=[a or b for a,b in re.findall(r'"""(CREATE .*?)"""|"(CREATE [^"\n]*)"',old,re.S)]
    assert len(ddl)==42
    assert hashlib.sha256('\n'.join(ddl).encode()).hexdigest()=='44cb5682fea62c7007edd1fb4427c09c035654016d3cd3a922c393390b3f47f2'
    for statement in ddl: db.execute(statement)
    db.executescript("""
        PRAGMA user_version=12;
        INSERT INTO entries VALUES('private','Try cedar',1),('shared','A blue door',2);
        INSERT INTO journal VALUES('private','Workshop',1,1,0),('shared','Paint',2,1,1);
        INSERT INTO chats VALUES(1,'thread','Unsent note',1);
        INSERT INTO grants VALUES('thread','shared');
        INSERT INTO drafts VALUES(1,'Independent journal draft');
        INSERT INTO memory_state VALUES(1,1,2);
        INSERT INTO memories VALUES('fact',1,'project_code','HARBOR-573','PROJECTS',NULL,NULL,1,1,NULL);
        INSERT INTO org_sets VALUES('a','private',1,NULL,'','SUMMARY','SAVED',1,1,1,1,1),
                                   ('b','private',1,NULL,'','SUMMARY','DRAFT',2,1,1,1,2);
        INSERT INTO org_cards VALUES('a',1,NULL,0,9,'WORDS','UNCLEAR','EXCERPT',NULL,'KEEP'),
                                    ('b',1,NULL,0,9,'WORDS','UNCLEAR','EDIT','Check cedar','REVIEW');
        INSERT INTO plans VALUES('prior',1,15000,'Original','',0,100,200,1);
        INSERT INTO plans VALUES('priorTask',1,15000,'Legacy task','',1,-1,-1,0);
    """)
    assert not list(db.execute('PRAGMA foreign_key_check'))

def records(db,tables):
    return {table:list(db.execute(f'SELECT * FROM "{table}" ORDER BY rowid')) for table in tables}

with tempfile.TemporaryDirectory() as folder:
    path=folder+'/test.db'
    def openDb():
        db=sqlite3.connect(path)
        db.execute('pragma foreign_keys=on')
        return db
    db=openDb()
    seed_schema12(db)
    tables=[row[0] for row in db.execute("SELECT name FROM sqlite_master WHERE type='table'")]
    original=records(db,tables)
    db.execute('BEGIN')
    for statement in stmts[3:]: db.execute(statement)
    db.rollback()
    assert db.execute('PRAGMA user_version').fetchone()==(12,)
    assert not db.execute("SELECT name FROM sqlite_master WHERE name='activity_work'").fetchone()
    db.execute('BEGIN')
    for statement in stmts[3:]: db.execute(statement)
    db.execute('PRAGMA user_version=13')
    db.commit()
    db.close()
    db=openDb()
    assert db.execute('PRAGMA user_version').fetchone()==(13,)
    assert records(db,tables)==original
    assert not list(db.execute('PRAGMA foreign_key_check'))
    assert db.execute(cols+" WHERE p.id='prior'").fetchone()[9:]==(None,)*9
    assert db.execute("SELECT count(*) FROM activity_work").fetchone()==(0,)
    print('PASS build 19 schema 12 → 13 SQLite rollback, reopen, preserved records, no inferred links or minutes')
    additions=re.findall(r'"""(CREATE .*?)"""',source('FieldSchema'),re.S)
    assert len(additions)==4
    db.execute('BEGIN')
    for statement in additions: db.execute(statement)
    db.execute('PRAGMA user_version=14')
    db.rollback()
    assert db.execute('PRAGMA user_version').fetchone()==(13,)
    assert not db.execute("SELECT name FROM sqlite_master WHERE name='timer_context'").fetchone()
    db.execute('BEGIN')
    for statement in additions: db.execute(statement)
    db.execute('PRAGMA user_version=14')
    db.commit()
    db.close()
    db=openDb()
    assert db.execute('PRAGMA user_version').fetchone()==(14,)
    assert records(db,tables)==original
    assert not list(db.execute('PRAGMA foreign_key_check'))
    stmts+=additions
    print('PASS schema 13 → 14 rollback, preservation and reopen')
    additions=[a or b for a,b in re.findall(r'"""(CREATE .*?)"""|"(CREATE [^"\n]*)"',source('CardData'),re.S)]
    assert len(additions)==5
    for commit in (False,True):
        db.execute('BEGIN')
        for statement in additions: db.execute(statement)
        db.execute('PRAGMA user_version=15')
        if commit: db.commit()
        else: db.rollback()
        db.close()
        db=openDb()
        assert db.execute('PRAGMA user_version').fetchone()==((15 if commit else 14),)
        assert bool(db.execute("SELECT name FROM sqlite_master WHERE name='plan_origins'").fetchone())==commit
        assert records(db,tables)==original
    assert db.execute('SELECT count(*) FROM plan_origins').fetchone()==(0,)
    db.execute("INSERT INTO plan_origins VALUES('prior','private',NULL,'a',1)")
    db.execute("DELETE FROM org_sets WHERE id='a'")
    assert not list(db.execute('SELECT * FROM plan_origins'))
    assert db.execute("SELECT title FROM plans WHERE id='prior'").fetchone()==('Original',)
    db.rollback()
    assert records(db,tables)==original and not list(db.execute('PRAGMA foreign_key_check'))
    stmts+=additions
    print('PASS schema 14 → 15 rollback, preservation, no implicit links and independent plan copies')
    assert all(stmt==db.execute("SELECT sql FROM sqlite_master WHERE name=?",(stmt.split()[2].split('(')[0],)).fetchone()[0] for stmt in stmts)
    climb=[a or b for a,b in re.findall(r'"""(CREATE .*?)"""|"(CREATE [^"\n]*)"',source('ClimbSchema'),re.S)]
    assert len(climb)==6
    for commit in (False,True):
        db.execute('BEGIN')
        for statement in climb: db.execute(statement)
        db.execute('PRAGMA user_version=16')
        if commit: db.commit()
        else: db.rollback()
        db.close()
        db=openDb()
        assert db.execute('PRAGMA user_version').fetchone()==((16 if commit else 15),)
        assert records(db,tables)==original
        assert not list(db.execute('PRAGMA foreign_key_check'))
        for statement in climb:
            name=statement.split()[2].split('(')[0]
            row=db.execute("SELECT sql FROM sqlite_master WHERE name=?",(name,)).fetchone()
            assert row==((statement,) if commit else None)
            if commit and statement.startswith('CREATE TABLE'):
                assert not db.execute('SELECT 1 FROM '+name).fetchone()
    stmts+=climb
    print('PASS schema 15 → 16 rollback, preservation, reopen and no inferred habit outcomes')
    raw=re.findall('"""(.*?)"""|"([^"\n]*)"',pl+'\n'+co,re.S)
    queries=[expand(l or s) for l,s in raw if (l or s).startswith(('SELECT ','$PLAN_COLUMNS','INSERT ','DELETE FROM ','UPDATE '))]
    for q in queries:
        try:db.execute('EXPLAIN '+q,(None,)*q.count('?'))
        except Exception as e: print('Error in',q);raise
    print('PASS',len(stmts),'schema declarations, legacy row after migration and',len(queries),'SQL expressions')
    def get(prefix):
        return next(q for q in queries if q.startswith(prefix))
    checks=[q for q in queries if q.startswith('SELECT 1 WHERE (SELECT count(*)')]
    assert len(checks)==2
    def validate():
        assert not list(db.execute('PRAGMA foreign_key_check'))
        for check in checks: assert not list(db.execute(check)),check
    day=ep(date(2024,4,6))
    def plan(id,task=0,done=0,day=day):db.execute(get('INSERT INTO plans(day'),(day,'Finish enclosure' if task else 'Design','',task, -1 if task else 1200, -1 if task else 480,done,id))
    plan('outcome',task=1)
    db.execute(get('INSERT INTO habits'),('habit','Print prep','BUILD'))
    for i in range(3): db.execute(get('INSERT INTO habit_actions'),('action'+str(i),'habit','Custom '+str(i),1,i))
    db.execute(get('INSERT INTO routines'),('rule','Workshop',day,3,0,-1,-1,'outcome','action1','Fit',0))
    db.execute(get('INSERT INTO routine_schedules'),('rule',day-6,3,0))
    db.execute(get('INSERT INTO routine_schedules'),('rule',day+1,5,0))
    assert list(db.execute(get('SELECT s.routine,s.target'),(day-6,)))==[('rule',3,0)]
    assert list(db.execute(get('SELECT s.routine,s.target'),(day+1,)))==[('rule',5,0)]
    print('PASS historical routine schedule and updated target')
    # Match the Sunday-based mask in saveRoutine, including dates before the Unix epoch.
    prune = get('DELETE FROM routine_skips WHERE routine=? AND day>=')
    for since in [day-6, -4]:
        dates=[since-6,since+1,since+2,since+8,since+9]
        for d in dates: db.execute(get('INSERT INTO routine_skips'),('rule',d))
        db.execute(prune,('rule',since,4,since))  # keep Tuesday and the prior week
        remaining=lambda: [r[0] for r in db.execute('SELECT day FROM routine_skips ORDER BY day')]
        assert remaining()==[since-6,since+2,since+9]
        db.execute(prune,('rule',since,0,since))  # weekly goal
        assert remaining()==[since-6]
        db.execute('DELETE FROM routine_skips')
    print('PASS schedule changes drop obsolete skips but preserve history')
    plan('session',done=1)
    db.execute(get('INSERT INTO session_details'),('session','rule','More tomorrow','Fit',1))
    db.execute(get('INSERT INTO activity_work'),('session','outcome',45))
    plan('repeat',day=day+1)
    db.execute(get('INSERT INTO activity_work'),('repeat','outcome',0))
    def totals():return list(db.execute(get('SELECT w.task_id,sum'),(day,)))
    assert totals()==[('outcome',1,45,0,1)]
    for id in ['tap','extra']:db.execute(get('INSERT INTO habit_taps'),(id,day,0,None,0,'action1'))
    attach=get('UPDATE habit_taps SET activity=?,from_session=0 WHERE id=? AND activity IS NULL')
    for id in ['tap','extra']:
        assert db.execute(attach,('session',id,day,day+1)).rowcount==1
        assert db.execute(attach,('session',id,day,day+1)).rowcount==0
    db.execute(get('INSERT INTO habit_taps'),('sunday',day+1,0,None,0,'action1'))
    assert db.execute(attach,('session','sunday',day,day)).rowcount==0
    assert db.execute(attach,('session','sunday',day,day+1)).rowcount==1
    validate()
    assert db.execute("SELECT day,activity FROM habit_taps WHERE id='sunday'").fetchone()==(day+1,'session')
    db.execute(get('UPDATE habit_taps SET activity=NULL WHERE activity=? AND from_session=0'),('session',day,day))
    assert db.execute("SELECT day,activity FROM habit_taps WHERE id='sunday'").fetchone()==(day+1,None)
    db.execute("DELETE FROM habit_taps WHERE id='sunday'")
    print('PASS cross-week tap reuse, day-only rejection and unlink on shortening')
    db.execute(get('INSERT INTO session_timer'),('timer','Testing',day+1,'rule','outcome','repeat',120000,-1,6000))
    assert totals()==[('outcome',1,45,0,1)]
    db.commit()
    db.execute("UPDATE activity_work SET minutes=500 WHERE activity='session'")
    db.rollback()
    assert totals()==[('outcome',1,45,0,1)]
    db.execute("UPDATE activity_work SET minutes=35 WHERE activity='session'")
    assert totals()==[('outcome',1,35,0,1)]
    db.execute("DELETE FROM habit_actions WHERE id='action1'")
    assert list(db.execute('SELECT suggestion FROM routines'))==[(None,)]
    assert list(db.execute('SELECT label FROM habit_taps'))==[('Custom 1',)]*2
    db.commit()
    db.close()
    db=openDb()
    validate()
    assert totals()==[('outcome',1,35,0,1)]
    assert list(db.execute('SELECT accumulated FROM session_timer'))==[(120000,)]
    db.execute("DELETE FROM plans WHERE id='outcome'")
    assert list(db.execute("SELECT task_id,minutes FROM activity_work WHERE activity='session'"))==[(None,35)]
    db.execute("DELETE FROM plans WHERE id='session'")
    assert list(db.execute('SELECT activity FROM habit_taps'))==[(None,)]*2
    validate()
    print("PASS single-counted minutes, no repeat credit, link reuse, correction, rollback, reopen, timer, action changes and retained history after removal")
    db.close()
