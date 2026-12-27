// Launches an isolated offline browser against this checkout only.
const {chromium} = require('playwright')
const assert = require('node:assert/strict')
const {pathToFileURL} = require('node:url')
const path = require('node:path')
const fs = require('node:fs')
const shots=process.argv[2]
if(shots)fs.mkdirSync(shots,{recursive:true})
async function verify(browser,width,height,scale,quiet){
  const c=await browser.newContext({offline:true, viewport:{width,height},reducedMotion:quiet?'reduce':'no-preference'})
  try{
    const p=await c.newPage(),errs=[],requests=[]
    p.setDefaultTimeout(3000)
    p.on('pageerror',e=>errs.push(e.message))
    p.on('request',r=>requests.push(r.url()))
    p.on('console',m=>{if(m.type()==='error')errs.push(m.text())})
    await p.goto(pathToFileURL(path.join(__dirname,'review.html')).href)
    if(scale!==100)await p.evaluate(s=>{document.documentElement.style.fontSize=s+'%'},scale)
    const cmd=async name=>p.locator((await p.locator('dialog[open]').count()?'dialog[open] ':'')+'[data-cmd="'+name+'"]:visible').first().click()
    const content=async(id,phrase)=>assert.ok((await p.locator('#'+id).innerText()).includes(phrase),phrase)
    const nums=async(...ns)=>assert.deepEqual((await p.locator('.metric strong').allTextContents()).map(Number),ns)
    async function go(i){
      if(width>920)await cmd('go'+i)
      else await p.selectOption('#picker',String(i))
    }
    async function frame(label){
      if(!quiet)await p.evaluate(()=>Promise.all(document.getAnimations().map(a=>a.finished)))
      else assert.equal(await p.evaluate(()=>document.getAnimations().length),0)
      assert.deepEqual(errs,[])
      const overflow=await p.evaluate(()=>[document.documentElement,...document.querySelectorAll('button,dialog[open],.metric,.scene')].filter(e=>e.clientWidth&&e.scrollWidth>e.clientWidth+1).map(e=>e.outerHTML.slice(0,120)))
      assert.deepEqual(overflow,[],label)
      if(scale>100)assert.ok(await p.evaluate(()=>document.getElementById('sky').getBoundingClientRect().top>document.getElementById('aim').getBoundingClientRect().bottom))
      if(shots&&label) {
        await p.mouse.move(0,0)
        await p.screenshot({path:path.join(shots,label+'-'+width+'.png'),fullPage:true})
      }
    }
    await frame('stop')
    await nums(30,30,47)
    await cmd('RESET');await nums(0,30,47)
    await content('note','Leaving my phone');await frame('recovery')
    await cmd('m7');await cmd('ask7');await content('sheet','nothing is sent')
    await cmd('m7');await cmd('star7');await cmd('m7');await content('sheet','Link a Journal star')
    await cmd('star7');await cmd('link7');await content('sheet','View linked star')
    await cmd('star7');await cmd('unlink7');await content('sheet','Link a Journal star')
    await cmd('plan');await content('sheet','blank activity')
    await p.keyboard.press('Escape')
    await cmd('hide');await content('note','Your progress')
    await cmd('next');await cmd('WIN');await nums(1,30,48)
    await cmd('undo');await nums(0,30,47)
    await go(1);await cmd('HOLD');await nums(12,12,16);await frame('build')
    await cmd('WIN');await nums(13,13,17)
    await go(2);await cmd('WIN');await nums(7,7,9);await frame('reduce')
    await cmd('m7');await cmd('write7');await cmd('reuse7');await content('sheet','tea bag')
    await p.click('#close');await cmd('next');await cmd('RESET');await content('note','tea bag')
    await cmd('hide');await content('note','Your progress')
    await go(3);await nums(9,9);await cmd('OBSERVE');await cmd('again');await nums(10,11);await frame('monitor')
    await p.click('#details');await cmd('mixed');await nums(30,30,47)
    await cmd('resolve');await frame('');await cmd('pickRESET');await nums(0,30,47)
    await p.click('#history');await content('sheet','I resisted');await content('sheet','I slipped');await p.click('#close')
    await p.click('#reset');await nums(30,30,47)
    await p.click('#quiet');await cmd('RESET');assert.equal(await p.evaluate(()=>document.getAnimations().length),0)
    assert.deepEqual(errs,[])
    assert.ok(requests.every(r=>r.startsWith('file:')))
    assert.deepEqual(await p.evaluate(()=>[localStorage.length,sessionStorage.length]),[0,0])
    console.log('PASS',width,height,scale+'%',quiet?'motion off':'motion on')
  }finally{await c.close()}
}
;(async()=>{
  const b=await chromium.launch({channel:'chrome',headless:true})
  try{for(const layout of [[1280,960,100,false],[390,844,100,false],[360,800,145,true],[320,760,200,true]])await verify(b,...layout)}
  finally{await b.close()}
})().catch(e=>{console.error(e);process.exitCode=1})
