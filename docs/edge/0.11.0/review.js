'use strict'
const {fresh,step,current}=EdgeDesign
const phone=document.querySelector('#phone'), tip=document.querySelector('#tip')
const names={calendar:'Calendar',habits:'Habits',routines:'Routines',journal:'Journal',discuss:'Discuss',memory:'Memory',settings:'Settings',search:'Search',climb:'The Climb',plan:'Activity',entry:'Entry',universe:'Personal Universe',star:'Milestone',ask:'Ask once',reflection:'Reflection'}
const paths={
  calendar:'M5 5h14q2 0 2 2v12q0 2-2 2H5q-2 0-2-2V7q0-2 2-2M3 10h18M7 3v4m10-4v4M8 15h3',
  journal:'M7 3h12v18H7a3 3 0 0 1-3-3V6a3 3 0 0 1 3-3M4 18a3 3 0 0 1 3-3h12M9 3v8l2-1.5 2 1.5V3',
  discuss:'M4 16a8 8 0 0 1-1-4C3 1 21 1 21 12c0 5-4 8-9 8-2 0-3-.3-4-.8L3 21zM8 12h.25m3.5 0H12m3.5 0h.25',
  lock:'M7 10V7a5 5 0 0 1 10 0v3M6 10h12a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2v-7a2 2 0 0 1 2-2M12 14v3',
  search:'M16 16l5 5M18 10.5a7.5 7.5 0 1 1-15 0 7.5 7.5 0 0 1 15 0',
  back:'M20 12H4m7-7-7 7 7 7',next:'M9 6l6 6-6 6',close:'M6 6l12 12M18 6 6 18',
  settings:'M4 7h6m4 0h6M4 17h10m4 0h2M10 5h4v4h-4zM14 15h4v4h-4z',
  memory:'M3 9l9-5 9 5-9 5zM3 13l9 5 9-5m-18 4 9 5 9-5',
  star:'M12 2 14 9 21 12 14 15 12 22 10 15 3 12 10 9z',
  climb:'M2 19l9-15 4 7 2-3 5 11H2M8 10l3 2 2-2'
}
const icon=k=>'<svg viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round"><path d="'+paths[k]+'"/></svg>'
const act=(cmd,label,cls='',alt='')=>'<button data-do="'+cmd+'" class="'+cls+'"'+(alt?' aria-label="'+alt+'" title="'+alt+'"':'')+'>'+label+'</button>'
const ico=(cmd,k,alt)=>act(cmd,icon(k),'ico',alt)
const row=(cmd,k,a,b='')=>act(cmd,(k?icon(k):'')+'<span class="copy">'+a+(b?'<span class="sub">'+b+'</span>':'')+'</span>'+icon('next'),'row')
const title=(a,b='')=>(b?'<div class="eyebrow">'+b+'</div>':'')+'<h2 tabindex="-1" class="title">'+a+'</h2>'
const card=(a,b)=>'<div class="card"><h3>'+a+'</h3><p class="sub">'+b+'</p></div>'
const orb='<i aria-hidden="true" class="orb"></i>'
const scene=()=>`<svg viewBox="0 0 350 194" aria-hidden="true" xmlns="http://www.w3.org/2000/svg">
<defs><linearGradient id="dusk" x2="0" y2="1"><stop stop-color="#241f46"/><stop offset=".56" stop-color="#805b9b"/><stop offset="1" stop-color="#e9a18e"/></linearGradient>
<radialGradient id="sun"><stop stop-color="#ffe5b1"/><stop offset="1" stop-color="#ffc48a" stop-opacity="0"/></radialGradient></defs>
<path fill="url(#dusk)" d="M0 0h350v194H0z"/><circle cx="259" cy="81" r="86" fill="url(#sun)"/><circle cx="259" cy="81" r="22" fill="#ffe0b1"/>
${Array.from({length:49},(_,i)=>'<circle cx="'+(i*73%349)+'" cy="'+(i*i*17%88)+'" r="'+(.45+i%5*.16)+'" fill="#fff" opacity=".62"/>').join('')}
<path fill="#80638f" d="M0 140 76 70 92 89 127 52 172 114 210 79 238 105 284 60 350 125V194H0"/>
<path fill="#d8bad4" d="m127 52-24 26 21-12 11 10 18 12zm157 8-22 22 20-11 9 7 4-1z"/>
<path fill="#483b70" d="M0 111 42 129 96 98 166 141 235 104 260 115 322 74 350 104V194H0"/>
<path fill="#271e44" d="M0 118 38 133 82 145 117 153 159 150 200 129 234 121 251 115 287 111 310 100 350 102V194H0"/>
<path d="M27 194 Q116 169 150 173T228 148Q235 142 201 141T241 119L308 101" stroke="#d9beed" stroke-width="2.5" fill="none"/>
<circle cx="204" cy="143" r="8" stroke="#ffe2af" fill="none"/><circle cx="204" cy="143" r="3" fill="#ffe2af"/>
<path d="M307 102V74l17 5-17 6" fill="#ffd7a9" stroke="#ffd7a9" stroke-width="2"/>
</svg>`
let s, offsets, menu, skew=0
const now=()=>Math.floor(performance.now())+skew
function go(type,data={}){s=step(s,{type,...data},now())}
function ready(){go('ready',{epoch:s.epoch,authorized:true,unlocked:true,eligible:true,foreground:true})}
function reset(){
  skew=0;s=fresh();offsets=[];menu=false;priorMenu=null;examplePlan='plan';go('prompt');ready()
}
function example(which) {
  reset()
  if (which==='back'){go('root',{page:'journal'});go('push',{page:'search'});offsets=[{cmd:'search',top:0}]}
  else {
    go('opt',{on:true});go('root',{page:'habits'});go('push',{page:'climb'})
    offsets=[{cmd:'climb',top:0}]
    if(which==='private'){
      go('push',{page:'reflection'});go('push',{page:'ask'})
      offsets.push({cmd:'reflection',top:0},{cmd:'ask',top:0})
    }
  }
}
function hero(top,heading,copy,buttons){
  return '<div class="body safe"><div class="hero"><div class="smallcaps">'+top+'</div>'+orb+
    '<h2 tabindex="-1">'+heading+'</h2><p>'+copy+'</p><div class="actions">'+buttons+'</div></div></div>'
}
function gate(){
  switch(s.phase){
    case 'suspended':case 'hidden':return hero('Simulation · Android','Home screen','Edge is in the background. Reopen it from the launcher or Recents.',act('openApp','Reopen Edge','cta'))
    case 'locked':return hero('NullXoid Edge','Vault locked','Unlock with your fingerprint or screen lock.',act('prompt',icon('lock')+'Unlock vault','cta'))
    case 'prompt':return hero('Simulation only','Waiting for Android','In Edge, confirm in the system prompt. No credentials are used in this preview.',act('confirm','Simulate approval','cta')+act('cancel','Cancel confirmation','outline'))
    case 'offer':return hero('Vault unlocked','Welcome back','Only the section was kept.',act('accept','Continue to '+names[s.hint.area],'cta')+act('skip','Start in Calendar','outline'))
  }
}
const tabs=page=>'<div class="segment">'+['calendar','routines','habits'].map(x=>act(x,names[x],x===page?'sel':'')).join('')+'</div>'
const headline=(p)=>'<div>'+title(p==='calendar'?'Tuesday, Dec 29':names[p],p==='calendar'?'Calendar · 2026':'Tuesday · 29 December')+'</div>'+tabs(p)
function section(p){
  if(s.covered && ['calendar','routines','habits'].includes(p))return title('Calendar')+card('Calendar hidden','Your plans and timer are hidden.')+act('reveal','Show calendar','cta')
  switch(p){
    case 'calendar':
      return headline(p)+'<div class="week">'+['M','T','W','T','F','S','S'].map((d,i)=>'<div class="'+(i===1?'today':'')+'">'+d+'<b>'+[28,29,30,31,1,2,3][i]+'</b></div>').join('')+'</div>'+
      act('plan','<span class="smallcaps">Up next · 9 AM</span><strong>Walk the ridge</strong><span class="sub">45 minutes</span>'+scene(),'card feature')+
      '<div><div class="between"><h3>Today</h3><small>3 plans</small></div>'+
      row('plan','','<span class="minor">9 AM</span>　 Walk the ridge')+
      row('print','','<span class="minor">1 PM</span>　 Print the map')+row('gear','','<span class="minor">6 PM</span>　 Pack a day bag')+'</div>'
    case 'habits':return headline(p)+act('climb','<span class="smallcaps">The Climb</span><strong>Morning walks</strong><span class="sub">30 days on track</span>'+scene(),'card feature')+card('Reading before bed','12 days on track')+card('Outdoor breaks','8 days observed')
    case 'routines':return headline(p)+card('Early start','7 AM · Breakfast and stretching')+card('Evening wind-down','9 PM · Reading and reflection')
    case 'plan':
      if(examplePlan==='print')return title('Print the map','Activity')+card('Tuesday, December 29','1 PM · 15 minutes')
      if(examplePlan==='gear')return title('Pack a day bag','Activity')+card('Tuesday, December 29','6 PM · 20 minutes')
      return title('Walk the ridge','Activity')+card('Tuesday, December 29','9 AM – 9:45 AM · 45 minutes')+card('Notes','Start at the old footbridge. Take the west trail.')
    case 'climb':return title('Morning walks','The Climb')+'<div class="scene">'+scene()+'<p>Milestone<strong>Day 30</strong></p></div><div class="metrics"><span><b>30</b><small>Current</small></span><span><b>30</b><small>Best</small></span><span><b>47</b><small>All days</small></span></div>'+row('reflection','journal','Day 30 reflection','December 28 · Private')+act('off','Simulate screen off','outline')
    case 'reflection':return title('Day 30','Private reflection')+card('December 28','Leaving my shoes by the door helped me get outside.')+act('ask','Ask once','cta')
    case 'ask':return title('Ask once','Sample answer')+card('What helped?','Leaving your shoes by the door helped you get outside.')+'<p class="muted">Closing clears the answer. Nothing goes to Discuss or Memory.</p>'+act('off','Simulate screen off','outline')
    case 'journal':return title('Journal','December 2026')+row('universe','star','Personal Universe')+row('entry','journal','A quiet ascent','December 28 · Milestone')+card('Trail notes','December 19 · A slow walk before breakfast.')
    case 'entry':return title('A quiet ascent','Journal · December 28')+card('From my journal','I reached the crest just as the clouds opened. I could see the river from the ridge.')
    case 'universe':return title('Personal Universe','Journal')+row('star','star','First sunrise on the ridge','December 28 · Milestone')
    case 'star':return title('First sunrise on the ridge','Milestone')+row('entry','journal','Open journal entry')
    case 'discuss':return title('Discuss')+card('Trail plans','What should I pack for tomorrow?')+row('entry','journal','A quiet ascent','Open the cited journal entry')+'<p class="muted">Fictional conversation. No model is running.</p>'
    case 'memory':return title('Memory')+card('Saved facts','Review your approved facts here. This sample contains no saved facts.')
    case 'settings':return title('Settings','Navigation')+'<label class="toggle"><span>Offer to return after unlock<span class="sub">Keep only a section shortcut for up to five minutes on this device. Lock vault clears it.</span></span><input type="checkbox" id="opt" '+(s.enabled?'checked':'')+'></label><label class="toggle"><span>Hide Calendar details<span class="sub">Try returning to a covered Calendar.</span></span><input type="checkbox" id="cover" '+(s.coverPolicy?'checked':'')+'></label>'
    case 'search':return title('Search')+'<div class="strip">'+icon('search')+'ridge · sample query</div><div><div class="smallcaps">Results</div>'+(s.coverPolicy?'':row('plan','calendar','Walk the ridge','Activity · December 29, 9 AM'))+row('entry','journal','A quiet ascent','Journal · December 28')+'</div>'
  }
}
function render(motion='',restore=null,focus=true){
  const page=current(s), caller=s.stack.at(-2)
  const can=s.phase==='open'
  const isCal=['calendar','habits','routines','climb','plan','reflection','ask'].includes(page)
  const selected=isCal?'calendar':['entry','universe','star'].includes(page)?'journal':page
  const back=caller|| (page!=='calendar'?'calendar':null)
  const active=menu?'menu':page
  let html=''
  if(!can){
    offsets=[];menu=false;html=gate()
  } else if(menu){
    html='<header>'+act('close',icon('back')+'Back','back')+ico('manual','lock','Lock vault')+'</header><div class="body flow sheet">'+title('Screens')+
      '<div>'+['calendar','journal','discuss','search','memory','settings'].map(k=>row(k,k,names[k],k===page?'Current screen':'')).join('')+'</div></div>'
  } else {
    const leading=back?act('back',icon('back')+'Back','back','Back to '+names[back]):'<div class="brandmark">'+orb+'Edge</div>'
    html='<header>'+leading+(page==='search'?'':ico('search','search','Search vault'))+ico('manual','lock','Lock vault')+'</header>'+
      '<div class="body '+motion+'"><div class="flow">'+section(page)+'</div></div>'+
      '<nav aria-label="Main screens">'+['calendar','journal','discuss','menu'].map(k=>act(k,'<i>'+(k==='menu'?orb:icon(k))+'</i>'+(names[k]||'Screens'),k===selected?'sel':'',names[k]||'Screens')).join('')+'</nav>'
  }
  phone.innerHTML=html
  phone.dataset.view=can?active:s.phase
  phone.querySelectorAll('.sel').forEach(el=>el.setAttribute('aria-current','page'))
  const body=phone.querySelector('.body')
  if(restore)body.scrollTop=restore.top
  const button=restore&&phone.querySelector('[data-do="'+restore.cmd+'"]')
  if(focus)(button||phone.querySelector('h2'))?.focus({preventScroll:true})
  const tips={hidden:'Only the user reopens Edge. The app never takes over the phone.',locked:'The locked view gives no clue about the previous section.',prompt:'This simulates confirmation. It does not access phone security.',offer:'Try Continue or advance five minutes to expire the shortcut.',search:'Open Walk the ridge. Back should return to the same result.',climb:'Screen off simulates a device lock. Lock vault deliberately forgets your place.',ask:'The answer and its caller history are discarded on interruption.'}
  tip.textContent=tips[can?active:s.phase]||(s.enabled?'Section shortcuts enabled for this example. Try Screen off.':'Shortcuts are off by default. Try the second path to see the proposed opt-in.')
  document.querySelector('[data-do="off"]').disabled=!can
  document.querySelector('[data-do="expire"]').disabled=!['hidden','locked','offer'].includes(s.phase)
  compact()
}
function compact(){phone.classList.toggle('compact',parseFloat(getComputedStyle(document.documentElement).fontSize)>20||phone.clientHeight<490)}
let examplePlan='plan', priorMenu=null
function command(cmd){
  let motion='',restore=null
  const origin={cmd,examplePlan,top:phone.querySelector('.body')?.scrollTop||0}
  if(cmd.startsWith('example-'))example(cmd.slice(8))
  else if(cmd==='reset'){reset();examplePlan='plan'}
  else if(cmd==='off'||cmd==='manual'){go(cmd==='off'?'screenOff':'manual',{sensitive:menu});priorMenu=null}
  else if(cmd==='expire'){skew+=300000;go('tick')}
  else if(cmd==='confirm')ready()
  else if(cmd==='skip'||cmd==='accept')go(cmd,{serial:s.serial})
  else if(['openApp','prompt','cancel'].includes(cmd))go(cmd)
  else if(cmd==='menu'){priorMenu=origin;menu=true}
  else if(cmd==='close'||(cmd==='back'&&menu)){menu=false;restore=priorMenu;priorMenu=null}
  else if(cmd==='back'){
    if(s.phase==='prompt')go('cancel')
    else if(s.phase==='open'&&s.stack.length===1&&current(s)==='calendar')go('hide')
    else {go('back');restore=offsets.pop();motion='return'}
  }
  else if(cmd==='reveal'){go('reveal')}
  else if(['calendar','routines','habits','discuss','journal','memory','settings'].includes(cmd)){
    if(!menu&&s.stack.length===1&&current(s)===cmd)return
    menu=false;offsets=[];priorMenu=null;go('root',{page:cmd});motion='fade'
  } else {
    if(cmd==='print'||cmd==='gear'||cmd==='plan')examplePlan=cmd
    const old=s
    go('push',{page:cmd==='print'||cmd==='gear'?'plan':cmd})
    if(s!==old){offsets.push(menu?priorMenu:origin);offsets=offsets.slice(-8)}
    menu=false;motion='forward'
  }
  if(s.phase!=='open'){examplePlan='plan';priorMenu=null}
  if(restore)examplePlan=restore.examplePlan
  render(motion,restore)
}
document.addEventListener('click',ev=>{
  const b=ev.target.closest('button[data-do]')
  if(b&&!b.disabled)command(b.dataset.do)
})
document.addEventListener('change',ev=>{
  const x=ev.target
  if(x.id==='theme')phone.dataset.theme=x.value
  if(x.id==='motion')document.body.classList.toggle('reduce',x.checked)
  if(x.id==='opt')go('opt',{on:x.checked})
  if(x.id==='cover'){go('cover',{on:x.checked});offsets=[];render()}
})
document.addEventListener('keydown',e=>{if(e.key==='Escape'){e.preventDefault();command('back')}})
window.addEventListener('resize',compact)
setInterval(()=>{const old=s;go('tick');if(s!==old)render()},500)
reset();render('',null,false)
