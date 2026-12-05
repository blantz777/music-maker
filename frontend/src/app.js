// Music Maker page: one question per page with Back and Next, then the song is made in one go
// (lyrics, then music) while the page polls. Every call goes to this service's own /api.

// Saved in the browser so a reloaded page or a locked phone carries on.
export const ANSWERS_KEY = 'musicmaker.answers'
export const PENDING_KEY = 'musicmaker.pendingSong'
// Polling: every 3 s; give up after 10 failed polls in a row.
export const POLL_MS = 3000
const MAX_FAILURES = 10
const PANELS = ['wizard', 'working', 'song']

/**
 * The pages, in order. kind: text (one line), long (a few lines), sounds (two optional
 * spellings), choice (a list from /api/choices; `other` adds a box to type one in).
 */
export const STEPS = [
  { id: 'to', kind: 'text', required: true, ask: () => 'Who is the song for?',
    hint: 'Just their first name.', placeholder: 'e.g. Dana' },
  { id: 'from', kind: 'text', required: true, ask: () => 'And who is it from?',
    hint: 'Your first name, the way they know you.', placeholder: 'e.g. Brian' },
  { id: 'sounds', kind: 'sounds', ask: () => 'Could either name be sung wrong?',
    hint: 'If a name isn’t said the way it’s spelled, write how it sounds (Siobhan → shiv-AWN). ' +
      'Leave these empty if the spelling is fine.' },
  { id: 'occasion', kind: 'choice', list: 'occasions', other: true, required: true,
    ask: () => 'What’s the occasion?' },
  { id: 'relationship', kind: 'choice', list: 'relationships', other: true, required: true,
    ask: a => `Who is ${a.to} to you?`, label: v => `My ${v}` },
  { id: 'howMet', kind: 'long', ask: a => `How did you and ${a.to} meet?`,
    hint: 'A sentence is plenty. Skip it if it doesn’t apply.',
    placeholder: 'e.g. We shared a bunk bed growing up in Ohio' },
  { id: 'thinkOf', kind: 'long', ask: a => `What comes to mind when you think of ${a.to}?`,
    hint: 'The more specific, the better the song.',
    placeholder: 'e.g. Her laugh carries across a parking lot' },
  { id: 'facts', kind: 'long', ask: () => 'Anything else the song should mention?',
    hint: 'Hobbies, pets, favorite sayings, inside jokes, a big year.',
    placeholder: 'e.g. Loves kayaking, burns every pizza, has a beagle named Biscuit' },
  { id: 'tone', kind: 'choice', list: 'tones', required: true, ask: () => 'How should it feel?' },
  { id: 'style', kind: 'choice', list: 'styles', other: true, required: true,
    ask: () => 'What style of music?' },
  { id: 'voice', kind: 'choice', list: 'voices', required: true, ask: () => 'Who should sing it?' },
  { id: 'tempo', kind: 'choice', list: 'tempos', required: true, ask: () => 'How fast?' },
  { id: 'length', kind: 'choice', list: 'lengths', required: true, ask: () => 'How long?',
    hint: 'Short songs are ready sooner and hold together best.' },
]

const DEFAULTS = { tempo: 'style', length: 'short' }
const STAGES = {
  LYRICS: ['✍️', 'Writing the lyrics…'],
  MUSIC: ['🎤', 'Singing your song…'],
}

let answers = { ...DEFAULTS }
let step = 0
let choices = {}
let ticker = null
let run = 0

// ── Helpers ──────────────────────────────────────────────────────────────────

const el = id => document.getElementById(id)
const sleep = ms => new Promise(r => setTimeout(r, ms))

export function escHtml(s) {
  return String(s)
    .replace(/&/g, '&amp;').replace(/</g, '&lt;')
    .replace(/>/g, '&gt;').replace(/"/g, '&quot;')
}

export function store(key, value) {
  try {
    if (value === null) localStorage.removeItem(key)
    else localStorage.setItem(key, JSON.stringify(value))
  } catch { /* private browsing: resume just won't work */ }
}

export function load(key) {
  try { return JSON.parse(localStorage.getItem(key)) } catch { return null }
}

/** "1:05" for 65 seconds. */
export function clock(seconds) {
  return `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, '0')}`
}

/** The options of a choice page as {id, label}: plain strings are their own id. */
export function options(s) {
  return (choices[s.list] || []).map(o => {
    const id = typeof o === 'string' ? o : o.id
    const label = typeof o === 'string' ? o : o.label
    return { id, label: s.label ? s.label(label) : label }
  })
}

function panel(name) {
  for (const p of PANELS) el(`panel-${p}`).classList.toggle('hidden', p !== name)
  window.scrollTo(0, 0)
}

function showError(message) {
  el('error-box').textContent = `⚠ ${message}`
  el('error-box').classList.remove('hidden')
}

// ── The questions ────────────────────────────────────────────────────────────

/** Whether the page's question is answered well enough to go on. */
export function answered(s) {
  return !s.required || Boolean((answers[s.id] || '').trim())
}

function answerHtml(s) {
  const value = answers[s.id] || ''
  if (s.kind === 'text') {
    return `<input type="text" id="input" maxlength="40" placeholder="${escHtml(s.placeholder)}" value="${escHtml(value)}" />`
  }
  if (s.kind === 'long') {
    return `<textarea id="input" maxlength="600" placeholder="${escHtml(s.placeholder)}">${escHtml(value)}</textarea>`
  }
  if (s.kind === 'sounds') {
    return ['to', 'from'].map(who => `
      <label class="field-label" for="sounds-${who}">${escHtml(answers[who])} sounds like</label>
      <input type="text" id="sounds-${who}" data-key="${who}SoundsLike" maxlength="40"
        value="${escHtml(answers[`${who}SoundsLike`] || '')}" />`).join('')
  }
  const opts = options(s)
  const listed = opts.some(o => o.id === value)
  const buttons = opts.map(o =>
    `<button type="button" class="choice${o.id === value ? ' selected' : ''}" data-value="${escHtml(o.id)}">${escHtml(o.label)}</button>`).join('')
  const other = s.other
    ? `<input type="text" id="input" class="other" maxlength="120" placeholder="Or type your own" value="${escHtml(listed ? '' : value)}" />`
    : ''
  return `<div class="choices">${buttons}</div>${other}`
}

function render() {
  const s = STEPS[step]
  el('error-box').classList.add('hidden')
  el('progress-bar').style.width = `${Math.round(((step + 1) / STEPS.length) * 100)}%`
  el('step-count').textContent = `Question ${step + 1} of ${STEPS.length}`
  el('question').textContent = s.ask(answers)
  el('hint').textContent = s.hint || ''
  el('answer').innerHTML = answerHtml(s)
  el('btn-back').classList.toggle('hidden', step === 0)
  el('btn-next').textContent = step === STEPS.length - 1 ? '🎵 Make my song' : 'Next'
  el('btn-next').disabled = !answered(s)
  el('earlier').classList.toggle('hidden', step !== 0 || !el('earlier-list').children.length)
  if (s.kind !== 'choice') el('answer').querySelector('input, textarea').focus()
}

function onInput(e) {
  const s = STEPS[step]
  const key = e.target.dataset.key || s.id
  answers[key] = e.target.value
  store(ANSWERS_KEY, answers)
  for (const b of el('answer').querySelectorAll('.choice')) b.classList.remove('selected')
  el('btn-next').disabled = !answered(s)
}

function onClick(e) {
  const choice = e.target.closest('.choice')
  if (!choice) return
  answers[STEPS[step].id] = choice.dataset.value
  store(ANSWERS_KEY, answers)
  render()
  // So Enter goes on, as it does from a text box.
  el('btn-next').focus()
}

function next(e) {
  e.preventDefault()
  if (!answered(STEPS[step])) return
  if (step < STEPS.length - 1) {
    turnTo(step + 1)
  } else {
    make()
  }
}

function back() {
  turnTo(step - 1)
}

function turnTo(page) {
  step = page
  render()
  window.scrollTo(0, 0)
}

// ── Making the song ──────────────────────────────────────────────────────────

async function make() {
  working({ stage: 'LYRICS' })
  try {
    const res = await fetch('/api/songs', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(answers),
    })
    const body = await res.json()
    if (!res.ok) throw new Error(body.error)
    store(PENDING_KEY, body.id)
    await poll(body.id)
  } catch (e) {
    failed(e.message)
  }
}

/** Asks after the song until it is done or has failed. */
async function poll(id) {
  const mine = ++run
  let failures = 0
  while (mine === run) {
    let job = null
    try {
      const res = await fetch(`/api/songs/${id}`)
      if (res.status === 404) return failed('That song is gone. Please make it again.')
      if (res.ok) job = await res.json()
    } catch { /* counted below */ }
    if (mine !== run) return
    if (!job) {
      if (++failures >= MAX_FAILURES) return failed('The Music Maker stopped answering. Please try again.')
    } else if (job.stage === 'DONE') {
      return showSong(job)
    } else if (job.stage === 'ERROR') {
      return failed(job.error)
    } else {
      failures = 0
      working(job)
    }
    await sleep(POLL_MS)
  }
}

function working(job) {
  const [icon, title] = STAGES[job.stage]
  el('working-icon').textContent = icon
  el('working-title').textContent = title
  el('working-lyrics-card').classList.toggle('hidden', !job.lyrics)
  el('working-song-title').textContent = job.title || ''
  el('working-lyrics').textContent = job.lyrics || ''
  if (ticker === null) {
    const began = Date.now()
    el('elapsed').textContent = clock(0)
    ticker = setInterval(() => {
      el('elapsed').textContent = clock(Math.round((Date.now() - began) / 1000))
    }, 1000)
    panel('working')
  }
}

function stopWorking() {
  run++
  clearInterval(ticker)
  ticker = null
  store(PENDING_KEY, null)
}

function failed(message) {
  stopWorking()
  panel('wizard')
  render()
  showError(message || 'Something went wrong. Please try again.')
}

function showSong(job) {
  stopWorking()
  el('song-title').textContent = job.title
  el('song-audio').src = `/api/songs/${job.id}/audio`
  el('song-download').href = `/api/songs/${job.id}/audio`
  el('song-lyrics').textContent = job.lyrics
  panel('song')
  loadEarlier()
}

async function openSong(id) {
  try {
    const res = await fetch(`/api/songs/${id}`)
    if (!res.ok) throw new Error()
    showSong(await res.json())
  } catch {
    showError('That song couldn’t be opened.')
  }
}

async function loadEarlier() {
  let songs = []
  try {
    const res = await fetch('/api/songs')
    if (res.ok) songs = await res.json()
  } catch { /* the list is a nicety */ }
  el('earlier-list').innerHTML = songs.map(s =>
    `<button type="button" class="earlier-song" data-id="${escHtml(s.id)}">
      <span>${escHtml(s.title)}</span>
      <span class="earlier-sub">for ${escHtml(s.to)} · ${escHtml(new Date(s.created).toLocaleDateString())}</span>
    </button>`).join('')
  el('earlier').classList.toggle('hidden', step !== 0 || !songs.length)
}

function wizard(at) {
  step = at
  panel('wizard')
  render()
}

function startOver() {
  answers = { ...DEFAULTS }
  store(ANSWERS_KEY, null)
  wizard(0)
}

// ── Start ────────────────────────────────────────────────────────────────────

export async function start() {
  answers = { ...DEFAULTS, ...load(ANSWERS_KEY) }
  step = 0
  el('step-form').addEventListener('submit', next)
  el('btn-back').addEventListener('click', back)
  el('answer').addEventListener('input', onInput)
  el('answer').addEventListener('click', onClick)
  el('btn-retake').addEventListener('click', make)
  el('btn-change').addEventListener('click', () => wizard(0))
  el('btn-new').addEventListener('click', startOver)
  el('earlier-list').addEventListener('click', e => {
    const song = e.target.closest('.earlier-song')
    if (song) openSong(song.dataset.id)
  })
  render()
  try {
    const res = await fetch('/api/choices')
    if (!res.ok) throw new Error()
    choices = await res.json()
  } catch {
    showError('The Music Maker isn’t answering. Please reload the page in a minute.')
    return
  }
  await loadEarlier()
  const pending = load(PENDING_KEY)
  if (pending) {
    working({ stage: 'LYRICS' })
    await poll(pending)
  }
}
