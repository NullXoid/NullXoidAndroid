// Original vector scenery. No web fonts, bitmaps, third-party scripts or runtime assets.
'use strict'
function landscape(w,h,goal,view,recovery,advance) {
  const {current,total,points}=view
  const monitor=goal==='MONITOR', bend=goal==='REDUCE', compact=w<550
  const [sky,dawn,lit,back,mid,base]={
    STOP:['#191331','#a176ca','#ffeace','#4f3a72','#2d214d','#161329'],
    BUILD:['#0e1236','#7969db','#a8e7ff','#3b437f','#24265b','#10112a'],
    REDUCE:['#102037','#44a99e','#d2ffb6','#255969','#12374d','#0e1c2b'],
    MONITOR:['#0e132e','#365ea3','#a3ebff','#273563','#191e44','#0e122b']
  }[goal]
  let seed=981
  function rand(){seed=(seed*16807)%2147483647;return seed/2147483647}
  const rx=w*(compact?.80:.81), ry=h*(compact?.416:.29), r=Math.min(w*.085,h*.158)
  const svg = []
  const add = s=>svg.push(s)
  const star=(x,y,s,c)=>`<path transform="translate(${x} ${y}) scale(${s})" d="M0 -1 Q.08 -.08 1 0 Q.08 .08 0 1 Q-.08 .08 -1 0 Q-.08 -.08 0 -1" fill="${c}"/>`
  add(`<svg viewBox="0 0 ${w} ${h}" xmlns="http://www.w3.org/2000/svg">
    <defs>
    <linearGradient id="night" x1="0" x2="0.4" y1="0" y2="1"><stop stop-color="#0e0c1e"/><stop offset=".38" stop-color="${sky}"/><stop offset=".85" stop-color="${dawn}"/></linearGradient>
    <radialGradient id="aura"><stop stop-color="${lit}"/><stop offset=".2" stop-color="${dawn}" stop-opacity=".77"/><stop offset="1" stop-color="${dawn}" stop-opacity="0"/></radialGradient>
    <linearGradient id="planet" x1="0" y1="1" x2=".3" y2="0"><stop stop-color="${lit}"/><stop offset=".4" stop-color="${back}"/><stop offset=".85" stop-color="${base}"/><stop offset="1" stop-color="${sky}"/></linearGradient>
    <linearGradient id="path" x2="0" y2="1"><stop stop-color="${mid}"/><stop offset="1" stop-color="${base}"/></linearGradient>
    <linearGradient id="fog" x2="0" y2="1"><stop stop-color="${lit}" stop-opacity="0"/><stop offset=".7" stop-color="${lit}" stop-opacity=".21"/><stop offset="1" stop-color="${lit}" stop-opacity="0"/></linearGradient>
    <filter id="light" x="-150%" y="-150%" width="400%" height="400%"><feGaussianBlur stdDeviation="3"/></filter></defs>
    <rect width="100%" height="100%" fill="url(#night)"/>
    <ellipse cx="${rx}" cy="${ry}" rx="${r*5.3}" ry="${r*3.7}" fill="url(#aura)"/>`)
  for(let i=0;i<Math.round(w*.46);i++){
    const x=rand()*w,y=rand()*h*.8
    if (x<w*.57 && y<h*.36) continue
    add(`<circle cx="${x}" cy="${y}" r="${.25+rand()*.8}" opacity="${.2+rand()*.65}" fill="white"/>`)
    if(i%26===0)add(star(x,y,2+rand()*3,lit))
  }
  if(!monitor){
    add(`<g transform="translate(${rx} ${ry}) rotate(-18)">
    <circle r="${r}" stroke="${lit}" stroke-width="5" fill="none" filter="url(#light)"/>
    <circle r="${r}" stroke="#f9ebff" stroke-width="1.2" fill="url(#planet)"/>`)
    if(!bend)for(let j=0;j<7;j++){
      const rr=r*(1.69+j*.115)
      add(`<path d="M${-r} -8 Q${-rr*1.58} -3 ${-rr} 1 C${-rr} ${r*.34} ${rr} ${r*.34} ${rr} 0 Q${rr*1.1} -5 ${r} -8" stroke="${j===1?'#fff':lit}" stroke-width="${j===1?2:.6}" opacity="${j===1?.94:.38}" fill="none"/>`)
    }
    add(star(r*.88,r*.2,8,'white')+'</g>')
  }
  for(let k=0;k<3;k++){
    let line=`M-20 ${h}`
    const n=compact?13:21
    for(let i=-1;i<=n+1;i++){
      const x=(i+rand()*.55)*w/n, y=h*((compact?.58:.5)+k*.165+rand()*.18)-x*.06
      line+=` L${x} ${y}`
      if(k===0)add(`<path d="M${x} ${y-4} l-66 68 32 -13 20 -22 Z" fill="${lit}" opacity=".15"/>`)
    }
    add(`<path d="${line} L${w+30} ${h} Z" fill="${[back,mid,base][k]}" opacity=".92"/>`)
    if(bend || k===0)add(`<ellipse cx="${w*.52}" cy="${h*(.58+.12*k)}" rx="${w*.7}" ry="${h*.12}" fill="url(#fog)" opacity="${bend?Math.max(.18,1-total/35):.48}"/>`)
  }
  for(let j=0;j<w/3;j++){
    const x=rand()*w,y=h*(.98-rand()*.15)-x*.09,t=5+rand()*23
    add(`<path d="M${x} ${y-t}l${-t*.23} ${t}h${t*.46}Z" fill="${base}" opacity=".85"/>`)
  }
  if(monitor){
    const y=h*.88
    add(`<g transform="translate(${w*.765} ${y}) scale(${compact?.75:1})">
      <path d="M-55 0 V-39 A55 55 0 0 1 55 -39 V0Z" fill="${mid}" stroke="${lit}"/>
      <path d="M-16 -91Q14 -75 9 -40H28Q29 -75 2 -94" fill="${base}"/>
      <path d="M-60 -40H60 M-42 -19h12m12 0h12m12 0h12m12 0h12" stroke="${lit}" stroke-width="4"/>
      <path d="M0 -70 l-33 -38" stroke="#9dcfed" stroke-width="14"/><path d="M-43 -103l18 -15" stroke="#fff" stroke-width="6"/>
    </g>`)
    for (let i=0;i<Math.min(32,total);i++){
      let x=w*(.09+((i*.613)%1)*.5),y=h*(.49+((i*.39)%1)*.32)
      add(star(x,y,5,'#fff'))
    }
  }else{
    const n=15, step=w/n
    const at=i=>[step*(i+.5),h*(.94-i*(compact?.023:.030))+(bend?Math.sin(i*.82)*h*.033:0)]
    const runner=Math.min(13,Math.floor(Math.log2(total+1)*1.45)+3)
    let path=`M0 ${at(0)[1]}`, done=path
    for(let i=0;i<n;i++){
      const [x,y]=at(i)
      path+=bend?` T${x+step/2} ${y}`:` V${y} H${x+step/2}`
      if(i===runner)done=path
    }
    add(`<path d="${path} V${h} H0Z" fill="url(#path)"/><path d="${path}" stroke="${dawn}" stroke-width="4" fill="none"/>
    <path d="${done}" stroke="${lit}" stroke-width="8" filter="url(#light)" fill="none"/>
    <path d="${done}" stroke="${lit}" stroke-width="2.6" fill="none"/>`)
    function figure(x,y,live){
      const c=live?'#fff':lit
      const person=`<circle cx="4" cy="-37" r="5" fill="${c}"/>
        <path d="M3 -28 L-2 -16 L-10 -2 M-2 -16 L10 -16 L10 -6 M-8 -21 L2 -28 L10 -23 L16 -28" fill="none" stroke="${c}" stroke-width="5.2" stroke-linecap="round" stroke-linejoin="round"/>
        <path d="M2 -31 Q-10 -25 -24 -32 Q-14 -20 0 -27Z" fill="${live?'#ffcf76':lit}"/>`
      add(`<g transform="translate(${x} ${y-2}) scale(${(compact?.78:1.08)*(live?1:.65)})" opacity="${live?1:recovery?.92:.66}"><g class="${live&&advance?'runner':''}"><g filter="url(#light)">${person}</g>${person}</g></g>`)
    }
    const [rx2,ry2]=at(runner)
    const show=points.slice(-3)
    show.forEach((pt,j)=>{
      const [x,y]=at(Math.max(1,Math.floor((j+.45)*runner/show.length)))
      if(recovery)add(`<path class="beam" d="M${x} ${y-18} Q${x+step*2} ${ry2-25} ${rx2} ${ry2-13}" fill="none" stroke="${lit}" opacity=".85" stroke-width="1.3"/>`)
      figure(x,y,false)
      add(`<g transform="translate(${Math.max(x,31)} ${y-(compact?39:52)})">
      <rect x="-27" y="-11" width="54" height="21" rx="10" fill="#110e25" opacity=".87"/>
      <text text-anchor="middle" y="4" font-size="11" font-family="Segoe UI, sans-serif" font-weight="600" fill="white">Day ${pt.step}</text></g>`)
    })
    figure(rx2,ry2,true)
  }
  add('</svg>')
  return svg.join('')
}
