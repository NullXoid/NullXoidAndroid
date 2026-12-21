"""Host SQLite checks for the SQL embedded in the Android planner.
Android instrumentation separately exercises the application, SQLCipher and the vault.
"""
from pathlib import Path
from datetime import date
import re,sqlite3,tempfile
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
with tempfile.TemporaryDirectory() as folder:
    path=folder+'/test.db'
    def openDb():
        db=sqlite3.connect(path)
        db.execute('pragma foreign_keys=on')
        return db
    db=openDb()
    db.execute('CREATE TABLE sources(message INTEGER, entry TEXT, PRIMARY KEY(message,entry))')
    for statement in stmts[:3]: db.execute(statement)
    db.execute("INSERT INTO plans VALUES('prior',1,15000,'Original','',0,-1,200,0)")
    for statement in stmts[3:]: db.execute(statement)
    assert db.execute(cols+" WHERE p.id='prior'").fetchone()[9:]==(None,)*9
    assert all(stmt==db.execute("SELECT sql FROM sqlite_master WHERE name=?",(stmt.split()[2].split('(')[0],)).fetchone()[0] for stmt in stmts)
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
        assert db.execute(attach,('session',id,day)).rowcount==1
        assert db.execute(attach,('session',id,day)).rowcount==0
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
