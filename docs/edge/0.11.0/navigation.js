/* Executable design model, not authorization code. The host supplies monotonic milliseconds.
   In Android only VaultController can report open, visible and recovery-complete. */
(function (root) {
  'use strict'
  const lifetime = 300000
  const areas = Object.freeze({
    calendar:'calendar', routines:'routines', habits:'habits', climb:'habits',
    plan:'calendar', journal:'journal', universe:'universe', star:'universe',
    discuss:'discuss', memory:'memory'
  })
  const roots = ['calendar','routines','habits','journal','discuss','memory','settings']
  const links = ['plan','search','climb','universe','star','entry','reflection','ask','review']
  const calendar = ['calendar','routines','habits','plan','climb','reflection','ask','review']
  const fresh = () => ({phase:'locked', stack:[], hint:null, enabled:false, coverPolicy:false, covered:false, epoch:0, serial:0})
  const current = s => s.stack.at(-1)
  function step(s, e, now) {
    if (!Number.isSafeInteger(now) || now < 0) throw Error('Elapsed time required')
    const update = patch => ({...s,...patch,serial:s.serial+1})
    const barrier = (phase,hint=null) => update({phase,hint,stack:[],covered:s.coverPolicy,epoch:s.epoch+1})
    const enter = page => update({phase:'open',hint:null,
      stack:[s.covered && calendar.includes(page) ? 'calendar' : page]})
    const visible = s.phase === 'open'
    const page = current(s)
    const valid = s.enabled && s.hint && now < s.hint.until &&
      !(s.covered && calendar.includes(s.hint.area)) ? s.hint : null
    switch (e.type) {
      case 'manual': case 'revoke': case 'death': case 'newTask': return barrier('locked')
      case 'restore': return barrier('recovery')
      case 'hide': case 'screenOff': case 'idle': {
        // Whitelist the current leaf only. An overlay veto never falls through to its parent.
        const area = Object.hasOwn(areas,page) ? areas[page] : null
        const mayOffer = visible && area && area!=='calendar' && s.enabled && !e.sensitive &&
          !(calendar.includes(area) && (s.coverPolicy || s.covered))
        const candidate = mayOffer ? {area,until:now+lifetime} :
          ['hidden','suspended','locked'].includes(s.phase) ? valid : null
        const grace = e.type==='hide' && (visible || s.phase==='suspended') && !e.immediate
        return barrier(e.type==='idle' ? 'locked' : grace ? 'suspended' : 'hidden',candidate)
      }
      case 'openApp': return ['hidden','suspended'].includes(s.phase) ? barrier('locked',valid) : s
      case 'prompt': return s.phase === 'locked' ? barrier('prompt',valid) : s
      case 'cancel': return s.phase === 'prompt' ? barrier('locked') : s
      case 'ready': {
        // NEW/restore must pass their normal gates. No unlock on a biometric callback alone.
        if (e.epoch !== s.epoch || !['prompt','suspended','recovery'].includes(s.phase) ||
            !e.foreground || !e.authorized || !e.unlocked || !e.eligible) return s
        if (e.firstSetup || e.replaced || s.phase === 'recovery') return enter('calendar')
        return valid ? update({phase:'offer',stack:[],hint:valid}) : enter('calendar')
      }
      case 'tick': {
        if (valid || !s.hint) return s
        return s.phase === 'offer' ? enter('calendar') : update({hint:null})
      }
      case 'accept': case 'skip':
        if (s.phase !== 'offer' || e.serial !== s.serial) return s
        return enter(e.type === 'accept' && valid ? valid.area : 'calendar')
      case 'cover': case 'opt': {
        if (!visible) return s
        if (e.type === 'opt') return update({enabled:!!e.on,hint:null})
        return update({covered:!!e.on,coverPolicy:!!e.on,hint:null,stack:e.on ? ['calendar'] : s.stack})
      }
      case 'reveal': return visible && page==='calendar' && s.covered ? update({covered:false}) : s
      case 'root':
        if (!visible || !roots.includes(e.page)) return s
        if (page===e.page && s.stack.length===1) return s
        return enter(e.page)
      case 'push':
        if (!visible || !links.includes(e.page) || page===e.page ||
            (s.covered && calendar.includes(e.page))) return s
        return update({stack:[...s.stack.slice(-8),e.page]})
      case 'back':
        if (e.cancelled) return s
        if (s.phase==='offer') return enter('calendar')
        if (!visible) return s
        if (s.stack.length>1) return update({stack:s.stack.slice(0,-1)})
        return page==='calendar' ? s : enter('calendar') // host delegates Back at the root
      default: return s
    }
  }
  const ticket = s => ({epoch:s.epoch, serial:s.serial})
  const accepts = (s,t) => s.phase==='open' && s.epoch===t.epoch && s.serial===t.serial
  const api = {fresh,current,step,ticket,accepts,lifetime}
  if (typeof module==='object') module.exports=api
  else root.EdgeDesign=api
})(globalThis)
