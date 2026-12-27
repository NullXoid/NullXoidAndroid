'use strict'
const assert = require('node:assert/strict')
const {project, reminder} = require('./progress.js')
const {test} = require('node:test')
const seed = {habit:'h',goal:'STOP',through:25000}
const tap = (day,outcome='WIN',id='x'+day,extra={})=>({day,outcome,id,goal:'STOP',habit:'h',...extra})
const read = (taps, picks=[], extra={})=>project({...seed,taps,picks,...extra})
const weeks = (n,start=1)=>Array.from({length:n},(_,i)=>tap(i+start))
const numbers = v=>[v.current,v.best,v.total]
const prior = [...weeks(17),tap(18,'RESET'),...weeks(30,19)]
const slip = [...prior,tap(49,'RESET')]
test('30/30/47 → 0/30/47 → 1/30/48, same earned milestones',()=>{
  const a=read(prior), b=read(slip), c=read([...slip,tap(50)])
  assert.deepEqual(numbers(a),[30,30,47])
  assert.deepEqual(numbers(b),[0,30,47])
  assert.deepEqual(numbers(c),[1,30,48])
  assert.deepEqual(a.points,b.points)
  assert.deepEqual(a.points,c.points)
  assert.deepEqual(c.points.map(m=>m.step),[1,7,30])
})
test('partial effort and blank days neither add nor reset',()=>{
  assert.deepEqual(numbers(read([...weeks(12),tap(13,'HOLD'),tap(90,'HOLD')])),[12,12,12])
  assert.deepEqual(numbers(read([tap(1),tap(99)])),[2,2,2])
})
test('legacy labels, translated labels and retired actions are never a classifier',()=>{
  const history=[tap(1,null,'old',{label:'I did it'}),tap(2,'RESET','new',{label:'I did it'})]
  assert.deepEqual(numbers(read(history)),[0,0,0])
  assert.equal(read(history).events,1)
  assert.equal(read([tap(1,'WIN','new',{label:'I did it',goal:'BUILD'})],[],{goal:'BUILD'}).total,1)
})
test('same day duplicates, midnight and order have no scoring effect',()=>{
  const rows=[tap(7,'WIN','z',{stamp:0}),tap(7,'HOLD','1'),tap(7,'WIN','a'),tap(8)]
  const v=read(rows)
  assert.deepEqual(v,read(rows.reverse()))
  assert.deepEqual(numbers(v),[2,2,2])
  assert.equal(v.points[0].tap,'a')
  assert.equal(v.events,4)
})
const mixed = [tap(1),tap(2,'RESET','r'),tap(2,'WIN','w'),tap(2,'HOLD','p'),tap(3)]
const choose = id=>({habit:'h',day:2,goal:'STOP',tap:id})
test('opposed outcomes freeze at the first unresolved day, never use partial or foreign choice',()=>{
  for (const picks of [[],[choose('p')],[choose('x1')],[choose('missing')],[{...choose('w'),habit:'another'}]]) {
    const v=read(mixed,picks)
    assert.equal(v.pending,2)
    assert.deepEqual(numbers(v),[1,1,1])
  }
})
test('both resolutions preserve the underlying events and allow later progress',()=>{
  assert.deepEqual(numbers(read(mixed,[choose('r')])),[1,1,2])
  assert.deepEqual(numbers(read(mixed,[choose('w')])),[3,3,3])
  assert.equal(read(mixed,[choose('w')]).events,5)
})
test('future, unrelated goals and other habits never leak into results',()=>{
  assert.deepEqual(read([tap(1),tap(2,'RESET','b',{goal:'REDUCE'}),tap(3,'RESET','c',{habit:'b'}),tap(25001)]),read([tap(1)]))
})
test('Monitor counts dated observations separately from taps and has no streak',()=>{
  const v=read([1,1,2,6].map((d,i)=>tap(d,'OBSERVE','m'+i,{goal:'MONITOR'})),[],{goal:'MONITOR'})
  assert.deepEqual(numbers(v),[null,null,3])
  assert.equal(v.events,4)
  assert.deepEqual(v.points.map(p=>p.step),[1])
})
test('Reduce tracks a chosen alternative, makes no inferred frequency claim',()=>{
  const v=read([tap(1),tap(2,'HOLD'),tap(3,'RESET'),tap(4)].map(t=>({...t,goal:'REDUCE'})),[],{goal:'REDUCE'})
  assert.deepEqual(numbers(v),[1,1,2])
})
test('reminder is strictly earlier, opt-in, in scope and unambiguous',()=>{
  const a=read(slip), ref=(tap,again=true)=>({tap,again})
  const notes=[ref('x1'),ref('x7'),ref('x48'),ref('other')]
  assert.equal(reminder(a,notes,49),'x7')
  assert.equal(reminder(a,[ref('x7',false),ref('x48')],49),'x48')
  assert.equal(reminder(a,[ref('x7')],7),null)
  assert.equal(reminder(a,[ref('other')],49),null)
  assert.equal(reminder(read(mixed),notes,49),null)
})
test('undo and correcting history can retract or move a marker',()=>{
  assert.equal(read(weeks(6)).points.length,1)
  assert.equal(read(weeks(7)).points.at(-1).tap,'x7')
  assert.equal(read([...weeks(7),tap(0)]).points.at(-1).tap,'x6')
  assert.deepEqual(read(slip.slice(0,-1)),read(prior))
})
test('365 and beyond emit no duplicate milestones',()=>{
  assert.deepEqual(read(weeks(400)).points.map(m=>m.step),[1,7,30,100,365])
})
test('invalid outcomes, duplicate IDs and corrupt picks fail closed',()=>{
  assert.throws(()=>read([tap(0,'OBSERVE')]))
  assert.throws(()=>read([tap(0,'ok')]))
  assert.throws(()=>read([tap(1),tap(1)]))
  assert.throws(()=>read(mixed,[choose('r'),choose('w')]))
})
test('100,000 records collapse to 500 distinct credited dates',()=>{
  const v=read(Array.from({length:100000},(_,i)=>tap(i%500,'WIN','id'+i)))
  assert.deepEqual(numbers(v),[500,500,500])
  assert.equal(v.events,100000)
})
test('generated later dates preserve total and best through gaps, holds and resets',()=>{
  let s=4417
  for(let trial=0;trial<30;trial++){
    const rows=[],won=new Set(),runs=[0]
    for(let i=0;i<100;i++){
      s=(s*16807)%2147483647
      const d=2*i+1, outcome=['WIN','WIN','RESET','HOLD',null][s%5]
      rows.push(tap(d,outcome))
      if(s%3===0)rows.push(tap(d,outcome,'repeat'+d))
      if(outcome==='WIN'){won.add(d);runs[runs.length-1]++}
      if(outcome==='RESET')runs.push(0)
      assert.deepEqual(numbers(read(rows)),[runs.at(-1),Math.max(...runs),won.size])
    }
    assert.deepEqual(read(rows),read([...rows].reverse()))
  }
})
