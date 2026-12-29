const {test} = require('node:test')
const assert = require('node:assert/strict')
const {fresh,step,current,ticket,accepts,lifetime} = require('./navigation')
const send = (s,type,data={},now=0) => step(s,{type,...data},now)
const flags = {authorized:true,unlocked:true,eligible:true,foreground:true}
const ready = (s,data={},now=0) => send(s,'ready',{epoch:s.epoch,...flags,...data},now)
const authenticate = (s,now=0) => ready(send(send(s,'openApp',{},now),'prompt',{},now),{},now)
const base = authenticate(fresh())
const opt = send(base,'opt',{on:true})
const root = (s,page) => send(s,'root',{page})
const push = (s,page) => send(s,'push',{page})
const accept = (s,t=0) => send(s,'accept',{serial:s.serial},t)
const climb = push(root(opt,'habits'),'climb')
test('default and explicit lock start on Calendar',()=>{
  assert.equal(base.enabled,false)
  assert.equal(current(authenticate(send(root(base,'discuss'),'screenOff'))),'calendar')
  assert.equal(current(authenticate(send(climb,'manual'))),'calendar')
})
test('screen off discards the stack and only offers the section after opening',()=>{
  const away=send(climb,'screenOff')
  assert.deepEqual(away.hint,{area:'habits',until:lifetime})
  assert.deepEqual(away.stack,[])
  assert.equal(accept(away),away)
  const offered=authenticate(away)
  assert.equal(offered.phase,'offer')
  assert.deepEqual(offered.stack,[])
  const done=accept(offered)
  assert.deepEqual(done.stack,['habits'])
  assert.equal(done.hint,null)
  assert.equal(accept(done),done)
})
test('background then screen-off or the opposite order never extends expiry',()=>{
  for(const pair of [['hide','screenOff'],['screenOff','hide']]){
    const s=send(send(climb,pair[0],{},20),pair[1],{},6000)
    assert.equal(s.hint.until,20+lifetime)
    assert.equal(current(accept(authenticate(s,10000),10000)),'habits')
  }
})
test('monotonic expiry before or during offer, including exact deadline',()=>{
  const out=send(climb,'idle')
  assert.equal(current(authenticate(out,lifetime)),'calendar')
  const offer=authenticate(out,lifetime-1)
  assert.equal(current(accept(offer,lifetime-1)),'habits')
  assert.equal(current(accept(offer,lifetime)),'calendar')
  assert.equal(current(send(offer,'tick',{},lifetime+1)),'calendar')
  assert.equal(send(out,'tick',{},lifetime).hint,null)
})
test('no prompt result alone, hidden delivery, recovery or stale callback can enter',()=>{
  const p=send(send(climb,'idle'),'prompt')
  for(const k of Object.keys(flags)) assert.equal(ready(p,{[k]:false}),p)
  assert.equal(ready(p,{epoch:p.epoch-1}),p)
  assert.equal(current(ready(p,{firstSetup:true})),'calendar')
  assert.equal(current(ready(p,{replaced:true})),'calendar')
  assert.equal(current(ready(send(p,'restore'))),'calendar')
  const cancelled=send(p,'cancel')
  assert.equal(ready(cancelled,{epoch:p.epoch}),cancelled)
  assert.equal(current(authenticate(cancelled)),'calendar')
  assert.equal(send(p,'screenOff').hint,null)
})
test('section policy is explicit and never borrows an ancestor',()=>{
  for(const [leaf,expected] of Object.entries({plan:'calendar',star:'universe',universe:'universe',
      search:'calendar',review:'calendar',ask:'calendar',entry:'calendar',reflection:'calendar'})){
    const s=authenticate(send(push(climb,leaf),'idle'))
    assert.equal(current(accept(s)),expected)
    if(['review','entry','search','reflection','ask'].includes(leaf))assert.equal(s.hint,null)
  }
  assert.equal(send(opt,'idle').hint,null)
  assert.equal(send(push(climb,'plan'),'idle').hint,null)
  assert.equal(send(climb,'hide',{sensitive:true}).hint,null)
  assert.equal(send(root(opt,'settings'),'idle').hint,null)
  for(const area of ['journal','discuss','memory','routines','habits']){
    assert.equal(current(accept(authenticate(send(root(opt,area),'idle')))),area)
  }
})
test('covered Calendar vetoes hint and deep links',()=>{
  const c=send(climb,'cover',{on:true})
  assert.deepEqual(c.stack,['calendar'])
  assert.equal(push(c,'plan'),c)
  assert.equal(send(c,'idle').hint,null)
  assert.equal(current(root(c,'habits')),'calendar')
  const offered=authenticate(send(climb,'idle'))
  assert.equal(current(accept({...offered,covered:true})),'calendar')
})
test('process death, task change, interrupted offer and opt-out forget',()=>{
  for (const type of ['death','newTask','restore','manual','revoke','hide']){
    assert.equal(send(authenticate(send(climb,'idle')),type).hint,null)
  }
  assert.equal(send(send(climb,'opt',{on:false}),'idle').hint,null)
})
test('authorized foreground refresh does not require a duplicate prompt',()=>{
  const hidden=send(root(opt,'journal'),'hide')
  assert.equal(ready(hidden).phase,'offer')
  assert.equal(ready(hidden,{authorized:false}),hidden)
  const offer=ready(hidden)
  assert.equal(send(offer,'back',{cancelled:true}),offer)
  assert.equal(current(send(offer,'back')),'calendar')
  assert.equal(current(send(offer,'skip',{serial:offer.serial})),'calendar')
  assert.equal(send(offer,'accept',{serial:offer.serial-1}),offer)
})
test('root, detail, cancelled Back, same leaf and bounded callers',()=>{
  let s=push(push(root(base,'journal'),'search'),'plan')
  assert.equal(push(s,'plan'),s)
  assert.equal(send(s,'back',{cancelled:true}),s)
  s=send(s,'back')
  assert.equal(current(s),'search')
  s=send(s,'back')
  assert.equal(current(s),'journal')
  s=send(s,'back')
  assert.equal(current(s),'calendar')
  assert.equal(send(s,'back'),s)
  for(let i=0;i<50;i++)s=push(s,i%2?'plan':'search')
  assert.equal(s.stack.length,9)
  assert.deepEqual(root(s,'discuss').stack,['discuss'])
})
test('late results drop even if the route looks the same again',()=>{
  const t=ticket(climb)
  assert.ok(accepts(climb,t))
  assert.ok(!accepts(send(push(climb,'search'),'back'),t))
  assert.ok(!accepts(send(climb,'manual'),t))
  assert.ok(!accepts(accept(authenticate(send(climb,'idle'))),t))
})
test('screen off always requires a new prompt even inside a grace period',()=>{
  const out=send(climb,'screenOff')
  assert.equal(ready(out),out)
  const late=send(out,'hide')
  assert.equal(ready(late),late)
  const immediate=send(climb,'hide',{immediate:true})
  assert.equal(ready(immediate),immediate)
})
test('revealing Calendar never disables cover for the next unlock',()=>{
  const c=send(opt,'cover',{on:true})
  const h=root(send(c,'reveal'),'habits')
  assert.ok(!h.covered && h.coverPolicy)
  const out=send(h,'idle')
  assert.equal(out.hint,null)
  assert.ok(authenticate(out).covered)
})
test('deterministic interruption sweep keeps protected stacks empty',()=>{
  const ops=['hide','screenOff','idle','manual','openApp','cancel','prompt','ready','back',
    'root','push','tick','opt','restore','accept','skip','revoke','death','newTask','cover']
  let s=climb,seed=72
  function rnd(n){seed=(Math.imul(seed,1664525)+1013904223)>>>0; return (seed>>>5)%n}
  for(let i=0;i<20000;i++){
    const type=ops[rnd(ops.length)]
    s=send(s,type,{...flags,epoch:s.epoch,serial:s.serial,on:!!rnd(2),page:['discuss','star','review','memory','plan','habits'][rnd(6)]},i*803)
    assert.ok(s.stack.length<=9)
    if(s.phase!=='open')assert.deepEqual(s.stack,[])
    if(s.hint)assert.deepEqual(Object.keys(s.hint).sort(),['area','until'])
    if(s.phase==='open')assert.equal(s.hint,null)
  }
})
