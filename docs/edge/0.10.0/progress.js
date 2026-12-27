// Portable design oracle for the host checks and the offline walkthrough.
// No database, clock, user text, prompt, IDs of linked plans or UI dependencies.
'use strict'
const Climb = (() => {
  const marks = [1, 7, 30, 100, 365]
  const goals = ['BUILD', 'STOP', 'REDUCE', 'MONITOR']
  const day = n => Number.isSafeInteger(n) && n >= -25567 && n <= 47846
  function requireThat(condition) {
    if (!condition) throw new Error('Invalid climb input')
  }
  const order = (a,b) => a.day - b.day || (a.id < b.id ? -1 : a.id > b.id ? 1 : 0)
  // Null means no explicit classification. A missing day is never an event.
  function project({habit, goal, through, taps, picks = []}) {
    requireThat(habit && goals.includes(goal) && day(through) && taps.length <= 100000)
    const observed = goal === 'MONITOR'
    const seen = new Set(), choices = new Map()
    for (const p of picks) {
      if (p.habit !== habit || p.goal !== goal || p.day > through) continue
      requireThat(day(p.day) && !choices.has(p.day))
      choices.set(p.day,p.tap)
    }
    const rows = []
    for (const t of taps) {
      if (t.habit !== habit || t.goal !== goal || t.day > through) continue
      requireThat(day(t.day) && typeof t.id === 'string' && t.id && !seen.has(t.id))
      seen.add(t.id)
      if (t.outcome == null) continue
      requireThat(observed ? t.outcome === 'OBSERVE' : ['WIN','HOLD','RESET'].includes(t.outcome))
      rows.push(t)
    }
    rows.sort(order)
    const points = [], days = []
    let current = 0, best = 0, total = 0, events = 0, pending = null
    for (let i = 0; i < rows.length;) {
      const start = i, date = rows[start].day
      while (i < rows.length && rows[i].day === date) ++i
      const batch = rows.slice(start, i)
      const wins = batch.find(t => t.outcome === 'WIN')
      const resets = batch.find(t => t.outcome === 'RESET')
      let rep = wins || resets || batch[0]
      if (wins && resets) {
        const chosen = batch.find(t => t.id === choices.get(date) && ['WIN','RESET'].includes(t.outcome))
        if (!chosen) { pending = date; break }
        rep = chosen
      }
      events += batch.length
      if (rep.outcome === 'RESET') current = 0
      else if (rep.outcome !== 'HOLD') {
        current++
        total++
        if (current > best) {
          best = current
          if (marks.includes(best)) points.push({day:date, tap:rep.id, step:best})
        }
      }
      days.push({day:date, tap:rep.id, outcome:rep.outcome, count:batch.length})
    }
    return {current:observed?null:current, best:observed?null:best, total, events, pending, points, days}
  }
  // Caller supplies only explicitly reusable note references for the current series.
  // Load the body only after rechecking the chosen note, tap, consent and vault session.
  function reminder(view, noteRefs, beforeDay) {
    if (view.pending !== null) return null
    const refs = new Set(noteRefs.filter(r => r.again === true).map(r => r.tap))
    const matches = view.points.filter(m => m.day < beforeDay && refs.has(m.tap))
    return (matches.find(m => m.step === 7) || matches.at(-1))?.tap ?? null
  }
  return {project, reminder, marks:Object.freeze(marks)}
})()
if (typeof module !== 'undefined') module.exports = Climb
