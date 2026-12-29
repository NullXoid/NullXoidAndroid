const {chromium}=require('playwright')
const assert=require('node:assert/strict')
const path=require('node:path')
const {pathToFileURL}=require('node:url')
const fs=require('node:fs')
const output=process.argv[2]
if(output) fs.mkdirSync(output,{recursive:true})
async function run(browser,width,height,scale,quiet){
  const c=await browser.newContext({offline:true, viewport:{width,height}, reducedMotion:quiet?'reduce':'no-preference'})
  try{
    const p=await c.newPage(), errors=[],urls=[]
    p.setDefaultTimeout(3000)
    p.on('pageerror',e=>errors.push(e.message))
    p.on('console',m=>{if(m.type()==='error')errors.push(m.text())})
    p.on('request',r=>urls.push(r.url()))
    await p.goto(pathToFileURL(path.resolve(__dirname,process.env.REVIEW_FILE||'review.html')).href)
    await p.evaluate(n=>{document.documentElement.style.fontSize=n+'%';dispatchEvent(new Event('resize'))},scale)
    const phone=p.locator('#phone')
    const cmd=async k=>{
      const inside=phone.locator('[data-do="'+k+'"]')
      const b=await inside.count()?inside.first():p.locator('aside [data-do="'+k+'"]')
      await b.click()
    }
    const view=async name=>assert.equal(await phone.getAttribute('data-view'),name)
    async function check(label,shot=false){
      if(quiet)assert.equal(await p.evaluate(()=>document.getAnimations().length),0)
      await p.evaluate(()=>Promise.all(document.getAnimations().map(a=>a.finished)))
      const overflow=await p.evaluate(()=>[document.documentElement,...document.querySelectorAll('#phone, .body, .flow, header, .card, button, .segment, nav, .hero, .actions, h2, .toggle')].filter(x=>x.clientWidth && x.scrollWidth>x.clientWidth+2).map(x=>x.tagName+' '+x.className+' '+x.scrollWidth+'/'+x.clientWidth))
      assert.deepEqual(overflow,[],label+' '+width+JSON.stringify(overflow))
      const small=await phone.locator('button').evaluateAll(bs=>bs.filter(b=>b.getBoundingClientRect().height<48||b.getBoundingClientRect().width<48).map(b=>b.dataset.do))
      assert.deepEqual(small,[],label+' controls '+small)
      assert.deepEqual(errors,[])
      if(shot&&output){
        await p.evaluate(()=>window.scrollTo(0,0))
        const file=path.join(output,label+'-'+width+'.png')
        if(width>820)await p.screenshot({path:file})
        else await phone.screenshot({path:file})
      }
    }
    async function clean(){
      assert.doesNotMatch(await phone.textContent(),/ridge|Habits|Morning walks|shoes|December|Private reflection|Ask once|Gemma|Day 30|Journal/i)
      assert.equal(await phone.locator('nav,header,.card,input').count(),0)
    }
    async function unlock(){
      await view('hidden');await clean()
      await cmd('openApp');await view('locked');await clean();await check('locked',width===390)
      await cmd('prompt');await clean();await check('prompt')
      await cmd('confirm')
    }
    await check('calendar',[1280,390].includes(width))
    await cmd('example-back');await view('search');await check('search')
    await cmd('plan');await view('plan');await check('plan')
    await cmd('back');await view('search')
    assert.equal(await p.evaluate(()=>document.activeElement.dataset.do),'plan')
    await p.keyboard.press('Escape');await view('journal')
    await cmd('universe');await cmd('star');await cmd('entry')
    for(const dest of ['star','universe','journal','calendar']){await cmd('back');await view(dest)}
    await cmd('menu');await check('screens',width===390)
    await cmd('close');assert.equal(await p.evaluate(()=>document.activeElement.dataset.do),'menu')
    await cmd('menu');await cmd('settings');assert.equal(await p.isChecked('#opt'),false)
    await p.check('#opt');await cmd('calendar');await cmd('habits');await cmd('climb')
    await check('climb',width===390)
    await cmd('off');await unlock();await view('offer');await check('return',[390,320,1280].includes(width))
    assert.ok(await phone.locator('.body').evaluate(e=>e.scrollHeight<=e.clientHeight+1),'Both offer actions visible')
    await cmd('accept');await view('habits');await check('habits')
    await cmd('off');await unlock();await cmd('expire');await view('calendar')
    await cmd('example-lock');await cmd('manual');await clean()
    await cmd('prompt');await cmd('cancel');await view('locked');await cmd('prompt');await cmd('confirm');await view('calendar')
    await cmd('example-private');await view('ask');await check('ask')
    await cmd('off');await unlock();await view('calendar');await cmd('menu');await cmd('settings')
    await p.click('#cover');await view('calendar')
    assert.doesNotMatch(await phone.textContent(),/Walk the ridge/)
    await cmd('search');assert.equal(await phone.locator('[data-do=plan]').count(),0)
    await cmd('back');await cmd('reveal')
    await cmd('off');await unlock();await view('calendar')
    assert.equal(await phone.locator('[data-do=reveal]').count(),1)
    await cmd('menu');await cmd('settings');assert.equal(await p.isChecked('#cover'),true);await p.click('#cover')
    await cmd('calendar');await cmd('print');await cmd('search');await cmd('plan');await cmd('back');await cmd('back')
    assert.match(await phone.textContent(),/Print the map/)
    await p.selectOption('#theme','light');await cmd('journal');await check('light',width===390)
    await p.selectOption('#theme','amoled');await cmd('discuss');await check('amoled')
    await cmd('reset');await cmd('off');await unlock();await view('calendar')
    assert.ok(urls.every(u=>u.startsWith('file:')))
    assert.equal(await p.evaluate(()=>localStorage.length+sessionStorage.length),0)
    assert.deepEqual(errors,[])
    console.log('PASS',width,height,scale+'%',quiet?'reduced':'standard')
  }finally{await c.close()}
}
;(async()=>{
  const b=await chromium.launch({channel:'chrome',headless:true})
  try{for(const v of [[390,844,100,false],[1280,960,100,false],[360,800,145,true],[320,760,200,true]])await run(b,...v)}
  finally{await b.close()}
})().catch(e=>{console.error(e);process.exitCode=1})
