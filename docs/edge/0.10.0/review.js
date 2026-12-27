'use strict'
// All strings and events here are invented. This preview has no Android or storage API.
const $ = id => document.getElementById(id)
const symbols = {
  STOP:'M20 15a9 9 0 0 1-11-11 9 9 0 1 0 11 11Z M17 3v6m-3-3h6',
  BUILD:'M2 19 10 5l5 9 3-5 5 10Z M7 11l3 2 3-2',
  MONITOR:'M1 12Q12 -2 23 12Q12 26 1 12Z M15 12a3 3 0 1 0-6 0a3 3 0 1 0 6 0',
  REDUCE:'M4 18C-2 3 13 7 20 3Q22 21 7 19 M3 22l12-12',
  WIN:'M4 13l5 5L21 6',HOLD:'M5 12h14 M12 3a9 9 0 1 1 0 18 9 9 0 1 1 0-18',
  RESET:'M5 9Q8 3 14 5T20 15Q17 22 8 19 M4 4v6h6',
  BEST:'M6 3h12v6a6 6 0 0 1-12 0Z M6 5H2Q2 12 6 12 M18 5h4q0 7-4 7 M12 15v5m-4 1h8',
  TOTAL:'M2 9 7 3h10l5 6-10 12Z M2 9h20m-10 12L8 9l4-6 4 6-4 12',
  STAR:'M12 2Q12 12 22 12Q12 12 12 22Q12 12 2 12Q12 12 12 2Z',
  CLOSE:'M5 5l14 14 M19 5 5 19', QUIET:'M8 4v16M16 4v16',
  CLOCK:'M3 12a9 9 0 1 1 9 9Q7 21 4 17 M12 6v6l4 2 M2 6v6h6'
}
const icon=(id,n=20)=>`<svg width="${n}" height="${n}" viewBox="0 0 24 24" aria-hidden="true" stroke="currentColor" fill="none" stroke-linecap="round" stroke-linejoin="round" stroke-width="1.8"><path d="${symbols[id]}"/></svg>`
const items=[
  {goal:'STOP',title:'Late-night scrolling',aim:'Put my phone away by 10 pm.',a:'#d1baff',wash:'#2b233e',names:['I resisted','I caught myself','I slipped'],n:30,prev:17,
    notes:['I put a paperback next to my pillow.','Leaving my phone across the room made it easier to fall asleep.','I reached for my book before I even thought about my phone.']},
  {goal:'BUILD',title:'Morning walk',aim:'Walk for 15 minutes before breakfast.',a:'#b4caff',wash:'#222c42',names:['I did it','I made a start','I missed it'],n:12,prev:4,
    notes:['I left my shoes beside the door.','Even one lap around the block counts.']},
  {goal:'REDUCE',title:'Afternoon coffee',aim:'Try herbal tea after lunch.',a:'#9ce3cb',wash:'#19312c',names:['I chose tea','I delayed it','I had coffee'],n:6,prev:2,
    notes:['Keeping a teapot on the desk helped.']},
  {goal:'MONITOR',title:'Focus breaks',aim:'Notice when I pause to stretch.',a:'#9adfff',wash:'#192b3f',names:['I noticed a pause'],n:9,prev:0,notes:[]}
]
const today=20814 // fixed example date
const date=d=>new Date(d*86400000).toLocaleDateString('en-US',{month:'short',day:'numeric',timeZone:'UTC'})
const title=g=>g[0]+g.slice(1).toLowerCase()
const metric=(name,n,key,color)=>`<div class="metric"><div class="badge" style="--ink:${color}">${icon(key,22)}</div><div><strong>${n}</strong><small>${name}</small></div></div>`
const reduced=matchMedia('(prefers-reduced-motion: reduce)')
let index=0, quiet=false, serial=0
const state=()=>items[index]
const event=(x,day,outcome)=>({habit:x.goal,goal:x.goal,id:'t'+(++serial),day,outcome})
const result=x=>Climb.project({habit:x.goal,goal:x.goal,taps:x.taps,picks:x.picks,through:x.day})
const confirmed=x=>x.taps.length>x.initial
function reset(){
  index=0
  for(const x of items){
    x.taps=[];x.picks=[];x.day=today;x.links=new Set()
    let d=today-x.n-x.prev-(x.prev?1:0)
    for(let i=0;i<x.prev;i++)x.taps.push(event(x,d++,'WIN'))
    if(x.prev)x.taps.push(event(x,d++,'RESET'))
    for(let i=0;i<x.n;i++)x.taps.push(event(x,d++,x.goal==='MONITOR'?'OBSERVE':'WIN'))
    x.initial=x.taps.length
    x.notes=result(x).points.flatMap((pt,i)=>x.notesSeed?.[i]?[{...pt,body:x.notesSeed[i],again:i===1}]:[])
  }
  render()
}
for(const x of items)x.notesSeed=x.notes
const button=(id,label,cls='link')=>`<button class="${cls}" data-cmd="${id}">${label}</button>`
function openPanel(h,body){
  $('heading').textContent=h
  $('sheet').innerHTML=body
  if(!$('panel').open)$('panel').showModal()
  $('close').focus()
}
function paint(advance=false){
  const x=state(),v=result(x),area=$('sky')
  const {width,height}=area.getBoundingClientRect()
  area.innerHTML=landscape(width,height,x.goal,v,v.days.at(-1)?.outcome==='RESET',advance)
}
function select(i){
  index=i
  render()
  if($('options').offsetWidth)$('options').children[i].focus()
}
function render(message='',animate=false){
  const x=state(),goal=x.goal,v=result(x),monitor=goal==='MONITOR'
  const pending=v.pending!==null, last=v.days.at(-1)
  const recorded=!pending&&last?.day===x.day
  const slip=last?.outcome==='RESET'&&!pending
  const names=monitor?['OBSERVE']:['WIN','HOLD','RESET']
  const canMove=!quiet&&!reduced.matches
  document.body.classList.toggle('moving',canMove&&animate)
  document.body.style.setProperty('--a',x.a)
  document.body.style.setProperty('--wash',x.wash)
  $('quiet').setAttribute('aria-pressed',String(!canMove))
  $('options').innerHTML=items.map((h,i)=>{
    const r=result(h),stat=r.pending!==null?'Review day':r.current==null?r.total+' dates observed':r.current+' in this run'
    return `<button data-cmd="go${i}" class="habit" aria-pressed="${i===index}"><span class="badge" style="--ink:${h.a}">${icon(h.goal,23)}</span><span>${h.title}<small>${title(h.goal)} · ${stat}</small></span></button>`
  }).join('')
  $('picker').value=String(index)
  $('climbTitle').innerHTML=icon(goal,18)+' The Climb　/　'+title(goal)
  $('title').textContent=x.title
  $('aim').textContent=x.aim
  $('metrics').innerHTML=(monitor?metric('Dates observed',v.total,'MONITOR',x.a)+metric('Observations',v.events,'STAR','#f6d69f'):
    metric('Current run',v.current,'BUILD',x.a)+metric('Best run',v.best,'BEST','#ffd587')+metric(goal==='REDUCE'?'Days choosing tea':'Days on track',v.total,'TOTAL','#95e1ce'))
  $('markers').innerHTML=v.points.map(p=>button('m'+p.step,icon('STAR',16)+'Day '+p.step)).join('')+
    `<span>${pending?'Through '+date(v.pending-1):'Milestones'}</span>`
  $('checkTitle').textContent=(pending?'Review day':recorded?'Checked in':'Check in')+' · '+date(x.day)
  if(pending) $('actions').innerHTML=button('resolve','Choose the day’s outcome','solid')
  else if(!recorded||last.outcome==='HOLD')$('actions').innerHTML=x.names.map((name,i)=>button(names[i],icon(monitor?'MONITOR':names[i],19)+name,i?'plain':'solid')).join('')+(recorded?button('next','Next day','plain'):'')
  else $('actions').innerHTML=button('next','Next day →','solid')+(slip?button('plan','Plan a small step','plain'):'')
  if(confirmed(x))$('actions').innerHTML+=button('undo','Undo last','plain')
  $('status').textContent=message||(pending?'The numbers stop before the unresolved date.':recorded&&slip?'Your '+v.total+' earlier days still count.':'')
  let ref=slip?Climb.reminder(v,x.notes,x.day):null
  const note=slip?x.notes.find(n=>n.tap===ref):null
  let body=''
  if(pending)body='<h3>Two answers, one day</h3><p>Keep both check-ins. You decide how this day counts.</p>'
  else if(note)body=`<div class="kicker">From your past self　·　Day ${note.step}</div><p>“${note.body}”</p><div class="row">${button('m'+note.step,'Open note')}${button('hide','Stop showing this')}</div>`
  else if(slip)body='<h3>Your progress is still here</h3><p>You can come back whenever you like.</p>'
  else if(monitor)body='<h3>Every observation stands on its own</h3><p>Recording a second pause on the same date adds an observation. The number of dates stays the same.</p>'+button('again','Log another pause')
  else if(recorded&&last.outcome==='HOLD')body='<h3>Partial effort recorded</h3><p>The run stays the same. You can still check in later today.</p>'
  else if(recorded&&v.points.some(p=>p.day===x.day))body=`<h3>Day ${v.current} reached</h3><p>This marker stays in Habits unless you choose a Journal star to link.</p>`+button('m'+v.current,'Review milestone')
  else if(confirmed(x))body=`<h3>${recorded?'Another day on track':'A fresh day'}</h3><p>${v.total} days on track in all. Your earlier markers are still here.</p>`
  else body='<div class="kicker">Try the example</div><p>'+['Log a slip, then look for a tip you wrote on Day 7.','Make a start and see how partial progress counts.','Choose tea today to reach the Day 7 marker.'][index]+'</p>'
  $('note').innerHTML=body
  paint(animate&&recorded&&last.outcome==='WIN')
}
function log(kind){
  const x=state()
  x.taps.push(event(x,x.day,kind))
  render(kind==='RESET'?'Your '+result(x).total+' earlier days still count.':kind==='HOLD'?'Your run stays the same.':kind==='OBSERVE'?'Observation recorded.':'Day recorded.',true)
}
function mixed(){
  reset()
  const x=state()
  x.taps.push(event(x,x.day,'WIN'),event(x,x.day,'RESET'))
  render()
}
function marker(step){
  const x=state(),p=result(x).points.find(p=>p.step===step)
  if(!p)return
  const n=x.notes.find(n=>n.tap===p.tap)
  openPanel('Day '+step+' · '+date(p.day),`<div class="kicker">${x.title}</div><p>${n?'“'+n.body+'”':'No reflection saved for this marker.'}</p>`+
    (n?button('ask'+step,'Preview Ask once','plain')+(x.goal!=='MONITOR'?button('againNote'+step,n.again?'Stop showing at setbacks':'Show at future setbacks','plain'):''):button('write'+step,'Leave a sample note','plain'))+
    button('star'+step,x.links.has(step)?'View linked star':'Link a Journal star','plain')+
    button('plan','Plan a small step','plain'))
}
const sample=x=>x.goal==='REDUCE'?'I put a tea bag in my lunch box the night before.':'A quiet moment gave me time to notice.'
function dispatch(cmd){
  const x=state(),v=result(x),i=Number(cmd.match(/\d+/)?.[0])
  const n=x.notes.find(note=>note.step===i&&v.points.some(pt=>pt.tap===note.tap))
  if(/^go\d/.test(cmd))return select(i)
  if(/^m\d/.test(cmd))return marker(i)
  if(/^againNote/.test(cmd)&&n){
    n.again=!n.again
    render()
    return marker(i)
  }
  if(/^write/.test(cmd)){
    const body=sample(x)
    return openPanel('A note to my future self','<p>“'+body+'”</p><small>Fictional example. '+(x.goal==='MONITOR'?'Notes stay with this observation.':'Save it privately or allow this climb to show it at a future setback.')+'</small>'+button('save'+i,'Save privately','plain')+(x.goal==='MONITOR'?'':button('reuse'+i,'Save and show at setbacks','solid')))
  }
  if(/^(save|reuse)/.test(cmd)){
    const point=v.points.find(m=>m.step===i)
    if(!point||n)return
    const body=sample(x)
    x.notes.push({...point,body,again:cmd.startsWith('reuse')})
    return marker(i)
  }
  if(/^ask/.test(cmd)&&n)return openPanel('Ask once',`<p>Only this excerpt and question would go to the on-device model.</p><div class="note">“${n.body}”</div><p>What small change could I try tomorrow?</p><small>Preview only. No model is connected and nothing is sent.</small>`+button('m'+i,'Back to marker','plain'))
  if(/^star/.test(cmd))return openPanel(x.links.has(i)?'Personal Universe':'Link a confirmed star?',`<p>Journal · “A quiet evening”</p><p>${x.links.has(i)?'This star opens Day '+i+'.':'The star keeps its own date and text. Your habit and reflection stay private.'}</p>`+
    button('m'+i,x.links.has(i)?'View climb':'Cancel','plain')+button((x.links.has(i)?'unlink':'link')+i,x.links.has(i)?'Remove link':'Confirm link','solid'))
  if(/^(un)?link/.test(cmd)){
    if(cmd.startsWith('un'))x.links.delete(i)
    else x.links.add(i)
    return marker(i)
  }
  if(cmd==='plan')return openPanel('Plan a small step','<p>Tomorrow · '+date(x.day+1)+'</p><p>In Edge, a blank activity opens for you to name and schedule. Your check-in and reflection stay out of its title and notes.</p>'+button('dismiss','Close preview','solid'))
  if(cmd==='resolve')return openPanel('Which describes the day?','<p>Both answers stay in History. Only your choice counts toward the run.</p>'+button('pickWIN','I resisted · Add a day','plain')+button('pickRESET','I slipped · Restart run','plain')+button('dismiss','Decide later'))
  if(cmd==='mixed'){$('panel').close();return mixed()}
  if(cmd.startsWith('pick')){
    x.picks=[{goal:x.goal,habit:x.goal,day:x.day,tap:x.taps.find(t=>t.day===x.day&&t.outcome===cmd.slice(4)).id}]
    $('panel').close();return render('Day reviewed. Both check-ins remain.')
  }
  if(cmd==='dismiss')return $('panel').close()
  if(cmd==='hide'){
    const id=Climb.reminder(v,x.notes,x.day)
    x.notes.find(n=>n.tap===id).again=false
    return render('The note stays in History.')
  }
  if(cmd==='undo'){
    const latest=x.taps.pop()
    x.day=latest.day
    x.picks=x.picks.filter(p=>p.day!==latest.day)
    x.links=new Set([...x.links].filter(s=>result(x).points.some(p=>p.step===s)))
    x.notes=x.notes.filter(n=>n.tap!==latest.id)
    return render('Last sample check-in removed.')
  }
  if(cmd==='next'){x.day++;return render()}
  log(cmd==='again'?'OBSERVE':cmd)
}
function adapt(){
  const narrow=innerWidth/parseFloat(getComputedStyle(document.documentElement).fontSize)<22
  document.body.classList.toggle('large',narrow)
  const compact=$('picker').clientWidth/parseFloat(getComputedStyle($('picker')).fontSize)<19
  $('picker').innerHTML=items.map((x,i)=>`<option value="${i}">${title(x.goal)}${compact?'':'　·　'+x.title}</option>`).join('')
  $('picker').value=String(index)
}
adapt()
new ResizeObserver(adapt).observe($('picker'))
$('picker').onchange=e=>select(+e.target.value)
$('close').innerHTML=icon('CLOSE')
$('close').onclick=()=>$('panel').close()
$('history').innerHTML=icon('CLOCK',18)+' History'
$('history').onclick=()=>{
  const x=state(), v=result(x)
  openPanel('Recent check-ins',x.taps.slice(-7).reverse().map(t=>`<p>${date(t.day)}　·　${x.names[['WIN','HOLD','RESET'].indexOf(t.outcome)]||x.names[0]}</p>`).join('')+
    '<div class="kicker">Milestones</div>'+v.points.map(p=>button('m'+p.step,'Day '+p.step+'<small>'+date(p.day)+'</small>','plain')).join(''))
}
$('details').onclick=()=>openPanel('The Climb','<p>Each date can add one day on track. A partial effort or an unrecorded day leaves your run unchanged. A recorded setback restarts it. Monitor counts observations only.</p><p>Use the pause icon to reduce motion or the circular arrow to reset these fictional examples. Nothing leaves this tab.</p>'+button('mixed','Reset and try a mixed day','plain'))
$('mixed').onclick=mixed
$('quiet').innerHTML=icon('QUIET')
$('quiet').onclick=()=>{quiet=!quiet;render(reduced.matches?'System reduced motion is on.':quiet?'Motion reduced.':'Motion enabled.')}
$('reset').innerHTML=icon('RESET')
$('reset').onclick=reset
reduced.onchange=()=>render()
document.addEventListener('click',e=>{
  const choice=e.target.closest('[data-cmd]')
  if(!choice)return
  dispatch(choice.dataset.cmd)
  if(!choice.isConnected&&!$('panel').open&&document.activeElement===document.body){
    const target=document.querySelector('[data-cmd="'+choice.dataset.cmd+'"]')||$('actions').querySelector('button')
    target?.focus({preventScroll:true})
  }
})
reset()
new ResizeObserver(()=>paint()).observe($('sky'))
