// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Brian Lantz

// Music Maker page: one question per page with Back and Next, then the song is made in one go
// (lyrics, then music) while the page polls; its cover is painted afterwards. An instrumental has
// a shorter set of questions (TUNE_STEPS), no lyrics and no singer. A song from the maker's own
// lyrics (OWN_STEPS) asks for the words and how they should sound; nothing is written. Every call
// goes to this service's own /api. Slideshows are in show.js.

import {
  api, busy, by, clock, deleting, el, escHtml, keeping, linked, maker, makerName, panel, proved, renaming,
  reportRow,
  reportedMark, reporting, rest, row, setMakerName, showError, sleep, visiting,
} from './ui.js'
import { openGift, openGiftForm, startGifts } from './gift.js'
import { openKept, openShowForm, startShows } from './show.js'

export { clock, escHtml }

// Saved in the browser so a reloaded page or a locked phone carries on.
export const ANSWERS_KEY = 'musicmaker.answers'
export const PENDING_KEY = 'musicmaker.pendingSong'
// Polling: every 3 s; give up after 10 failed polls in a row.
export const POLL_MS = 3000
const MAX_FAILURES = 10
// The cover is painted after the song: asked for every 10 s, for at most 15 minutes.
export const COVER_MS = 10000
const COVER_TRIES = 90
const SONG_NOTE =
  'A song takes a couple of minutes. It’s fine to leave this page; come back and it will be here.'

/**
 * The pages, in order. kind: text (one line), long (a few lines), sounds (two optional
 * spellings), choice (a list from /api/choices; `other` adds a box to type one in).
 */
export const STEPS = [
  { id: 'to', kind: 'text', required: true, ask: () => 'Who is the song for?',
    hint: 'Just their first name.', placeholder: 'e.g. Dana' },
  { id: 'from', kind: 'text', required: true, ask: () => 'And who is it from?',
    hint: 'Your first name, the way they know you.', placeholder: 'e.g. Brian' },
  { id: 'sounds', kind: 'sounds', optional: true,
    ask: () => 'Optional: is either name said differently than it’s spelled?',
    hint: 'Most names are sung right as they are, so most people leave this page empty and ' +
      'press Skip. Only for a name that isn’t said the way it’s spelled, write how it sounds ' +
      '(Siobhan → shiv-AWN). “Hear it sung” plays a few seconds of the singer singing the name, ' +
      'so you needn’t make a whole song to find out.' },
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
  { id: 'avoid', kind: 'long', ask: () => 'Anything the song should leave out?',
    hint: 'Sore subjects, names, anything that wouldn’t be funny to them. Leave this empty if ' +
      'nothing is off-limits.',
    placeholder: 'e.g. Her ex, the job she just left' },
  { id: 'tone', kind: 'choice', list: 'tones', required: true, ask: () => 'How should it feel?' },
  { id: 'teasing', kind: 'choice', list: 'teasings', required: true,
    ask: a => `How much should it tease ${a.to}?`,
    hint: 'From none at all to a full roast. It only ever teases about what you’ve told it.' },
  { id: 'style', kind: 'choice', list: 'styles', other: true, required: true,
    ask: () => 'What style of music?' },
  { id: 'voice', kind: 'choice', list: 'voices', required: true, ask: () => 'Who should sing it?' },
  { id: 'tempo', kind: 'choice', list: 'tempos', required: true, ask: () => 'How fast?' },
  { id: 'length', kind: 'choice', list: 'lengths', required: true, ask: () => 'How long?',
    hint: 'Short songs are ready sooner and hold together best.' },
  { id: 'cover', kind: 'long', ask: () => 'What should the cover show?',
    hint: 'A picture for the song, with its title on it. It is painted after the song is ready ' +
      '(about five minutes). Leave this empty and Music Maker picks a scene.',
    placeholder: 'e.g. A red kayak on a calm lake at sunrise, watercolor' },
]

/** An instrumental's pages: nothing about people, since there are no words to put them in. */
export const TUNE_STEPS = [
  { id: 'title', kind: 'text', max: 80, required: true, ask: () => 'What is the piece called?',
    hint: 'Its title, as it will be listed and lettered on the cover.',
    placeholder: 'e.g. Morning on the Lake' },
  { id: 'feeling', kind: 'choice', list: 'feelings', other: true, required: true,
    ask: () => 'What feeling should the music convey?',
    hint: 'Pick one, or say it in your own words.' },
  { id: 'cover', kind: 'long', ask: () => 'How should the cover look?',
    hint: 'A picture for the piece, with its title on it. It is painted after the music is ready ' +
      '(about five minutes). Leave this empty and Music Maker picks a scene.',
    placeholder: 'e.g. A red kayak on a calm lake at sunrise, watercolor' },
  STEPS.find(s => s.id === 'style'),
  STEPS.find(s => s.id === 'tempo'),
  { id: 'length', kind: 'choice', list: 'lengths', required: true, ask: () => 'How long?' },
]

/**
 * The pages of a song sung to its maker's own lyrics: the words, then what kind of song they are.
 * Nothing about people, since nothing is written. kind lyrics: a tall box for the whole text.
 */
export const OWN_STEPS = [
  { id: 'title', kind: 'text', max: 80, required: true, ask: () => 'What is your song called?',
    hint: 'Its title, as it will be listed and lettered on the cover.',
    placeholder: 'e.g. The Long Way Home' },
  { id: 'words', kind: 'lyrics', required: true, ask: () => 'What are the lyrics?',
    hint: 'Type or paste them, one sung line per line, up to about 80 lines. They are sung as ' +
      'you wrote them. A line such as [Verse 1] or [Chorus] on its own starts a section; ' +
      'they help the song take shape, and it works without them.',
    placeholder: '[Verse 1]\nThe first line of your song\n…\n\n[Chorus]\n…' },
  STEPS.find(s => s.id === 'style'),
  { id: 'feeling', kind: 'choice', list: 'feelings', other: true, required: true,
    ask: () => 'How should the song feel?',
    hint: 'Pick one, or say it in your own words.' },
  STEPS.find(s => s.id === 'voice'),
  STEPS.find(s => s.id === 'tempo'),
  STEPS.find(s => s.id === 'cover'),
]

/** The `kind` answer of music without words. */
export const INSTRUMENTAL = 'instrumental'
/** The `kind` answer of a song sung to its maker's own lyrics. */
export const OWN = 'lyrics'
const DEFAULTS = { tempo: 'style', length: 'short', teasing: 'none' }
const STAGES = {
  LYRICS: ['✍️', 'Writing the lyrics…'],
  MUSIC: ['🎤', 'Singing your song…'],
  PLAYING: ['🎹', 'Playing your music…'],
}

let answers = { ...DEFAULTS }
let step = 0
let choices = {}
let run = 0
let coverRun = 0
// The songs as last listed: the list says which of them were reported.
let listed = []
// The song on the page, and the answers it was made from. Only its maker is told the answers
// (GET /api/songs/<id>/answers); for anyone else `kept` stays null and the buttons that need
// them stay away.
let open = null
let kept = null
// Where a failure goes back to: the questions, or the page that sings the same lyrics again.
let from = 'wizard'
const MINE = ['btn-retake', 'btn-resing', 'btn-change']

// ── Helpers ──────────────────────────────────────────────────────────────────

export function store(key, value) {
  try {
    if (value === null) localStorage.removeItem(key)
    else localStorage.setItem(key, JSON.stringify(value))
  } catch { /* private browsing: resume just won't work */ }
}

export function load(key) {
  try { return JSON.parse(localStorage.getItem(key)) } catch { return null }
}

/** The options of a choice page as {id, label}: plain strings are their own id. */
export function options(s) {
  return (choices[s.list] || []).map(o => {
    const id = typeof o === 'string' ? o : o.id
    const label = typeof o === 'string' ? o : o.label
    return { id, label: s.label ? s.label(label) : label }
  })
}

// ── The questions ────────────────────────────────────────────────────────────

/** The pages of what is being made: a song's, an instrumental's, or a song from one's own lyrics. */
function pages() {
  if (answers.kind === OWN) return OWN_STEPS
  return answers.kind === INSTRUMENTAL ? TUNE_STEPS : STEPS
}

/** Whether the page's question is answered well enough to go on. */
export function answered(s) {
  return !s.required || Boolean((answers[s.id] || '').trim())
}

function answerHtml(s) {
  const value = answers[s.id] || ''
  if (s.kind === 'text') {
    return `<input type="text" id="input" maxlength="${s.max || 40}" placeholder="${escHtml(s.placeholder)}" value="${escHtml(value)}" />`
  }
  if (s.kind === 'long') {
    return `<textarea id="input" maxlength="600" placeholder="${escHtml(s.placeholder)}">${escHtml(value)}</textarea>`
  }
  if (s.kind === 'lyrics') {
    return `<textarea id="input" class="lyrics-edit" maxlength="5000" placeholder="${escHtml(s.placeholder)}">${escHtml(value)}</textarea>`
  }
  if (s.kind === 'sounds') {
    return ['to', 'from'].map(who => `
      <label class="field-label" for="sounds-${who}">${escHtml(answers[who])} sounds like</label>
      <div class="hear-row">
        <input type="text" id="sounds-${who}" data-key="${who}SoundsLike" maxlength="40"
          placeholder="Leave empty if it’s said as spelled"
          value="${escHtml(answers[`${who}SoundsLike`] || '')}" />
        <button type="button" class="hear" data-who="${who}">${HEAR}</button>
      </div>`).join('') + '<p class="hear-note" id="hear-note" aria-live="polite"></p>'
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

/** The Next button: "Skip" on an optional page left empty, and off until a required one is answered. */
function nextButton(s) {
  const empty = [...el('answer').querySelectorAll('input')].every(i => !i.value.trim())
  const go = s.optional && empty ? 'Skip' : 'Next'
  const make = answers.kind === INSTRUMENTAL ? '🎹 Make my music' : '🎵 Make my song'
  el('btn-next').textContent = step === pages().length - 1 ? make : go
  el('btn-next').disabled = !answered(s)
}

function render() {
  const s = pages()[step]
  el('error-box').classList.add('hidden')
  el('progress-bar').style.width = `${Math.round(((step + 1) / pages().length) * 100)}%`
  el('step-count').textContent = `Question ${step + 1} of ${pages().length}`
  el('question').textContent = s.ask(answers)
  el('hint').textContent = s.hint || ''
  el('answer').innerHTML = answerHtml(s)
  nextButton(s)
  if (s.kind !== 'choice') el('answer').querySelector('input, textarea').focus()
}

function onInput(e) {
  const s = pages()[step]
  const key = e.target.dataset.key || s.id
  answers[key] = e.target.value
  store(ANSWERS_KEY, answers)
  for (const b of el('answer').querySelectorAll('.choice')) b.classList.remove('selected')
  nextButton(s)
}

const HEAR = '🔊 Hear it sung'

/**
 * Plays a few seconds of the singer singing a name: how it sounds if that is written, else as
 * spelled. The clip takes about 12 seconds to make, or a minute when the singer has to load
 * first, and one is made at a time.
 */
async function hear(button) {
  const who = button.dataset.who
  const sounds = (answers[`${who}SoundsLike`] || '').trim()
  const note = el('hear-note')
  const buttons = [...el('answer').querySelectorAll('.hear')]
  for (const b of buttons) b.disabled = true
  button.textContent = 'Singing…'
  note.textContent = 'The singer is singing it. This takes a few seconds, or up to a minute the first time.'
  let said = 'It couldn’t be sung just now. Try again.'
  let player = null
  try {
    const res = await fetch(api('api/sounds'), {
      method: 'POST',
      headers: maker({ 'Content-Type': 'application/json' }),
      body: JSON.stringify({ name: answers[who], soundsLike: sounds }),
    })
    if (res.ok) {
      const clip = new Audio(URL.createObjectURL(await res.blob()))
      // A phone may not start sound this long after the tap: then the player is shown to press.
      const started = await clip.play().then(() => true, () => false)
      if (!started) { clip.controls = true; player = clip }
      said = `${started ? 'That was' : 'Press play to hear'} “${sounds || answers[who]}” as the singer reads it. ` + (sounds
        ? 'Still wrong? Change how it sounds and listen again.'
        : 'Wrong? Write how it sounds and listen again.') + ' A song can still come out a little different.'
    } else {
      said = (await res.json()).error || said
    }
  } catch { /* said above */ }
  // The page may have moved on while the clip was made.
  if (!note.isConnected) return
  note.textContent = said
  if (player) note.append(player)
  for (const b of buttons) { b.disabled = false; b.textContent = HEAR }
}

function onClick(e) {
  const hearing = e.target.closest('.hear')
  if (hearing) { hear(hearing); return }
  const choice = e.target.closest('.choice')
  if (!choice) return
  answers[pages()[step].id] = choice.dataset.value
  store(ANSWERS_KEY, answers)
  render()
  // So Enter goes on, as it does from a text box.
  el('btn-next').focus()
}

function next(e) {
  e.preventDefault()
  if (!answered(pages()[step])) return
  if (step < pages().length - 1) {
    turnTo(step + 1)
  } else {
    make()
  }
}

function back() {
  if (step === 0) return home()
  turnTo(step - 1)
}

/** The landing page: what to make, and what was made before. */
function home() {
  coverRun++
  panel('home')
}

function turnTo(page) {
  step = page
  render()
  window.scrollTo(0, 0)
}

// ── Making the song ──────────────────────────────────────────────────────────

async function make() {
  from = 'wizard'
  // An instrumental has no lyrics to wait for, and one's own lyrics are there already.
  const ready = { [INSTRUMENTAL]: { stage: 'MUSIC', title: answers.title },
    [OWN]: { stage: 'MUSIC', title: answers.title, lyrics: answers.words } }
  working(ready[answers.kind] || { stage: 'LYRICS' })
  try {
    const res = await fetch(api('api/songs'), {
      method: 'POST',
      headers: await proved(maker({ 'Content-Type': 'application/json' })),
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
      const res = await fetch(api(`api/songs/${encodeURIComponent(id)}`))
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
  // An instrumental is played, not sung: it is the one kind of music made without lyrics.
  const played = job.stage === 'MUSIC' && !job.lyrics && answers.kind === INSTRUMENTAL
  const [icon, title] = STAGES[played ? 'PLAYING' : job.stage]
  el('working-lyrics-card').classList.toggle('hidden', !job.lyrics)
  el('working-song-title').textContent = job.title || ''
  el('working-lyrics').textContent = job.lyrics || ''
  busy(icon, title, SONG_NOTE)
}

function stopWorking() {
  run++
  rest()
  store(PENDING_KEY, null)
}

function failed(message) {
  stopWorking()
  panel(from)
  if (from === 'wizard') render()
  showError(message || 'Something went wrong. Please try again.')
}

function showSong(job) {
  stopWorking()
  el('song-title').textContent = job.title
  el('song-audio').src = api(`api/songs/${job.id}/audio`)
  el('song-download').href = api(`api/songs/${job.id}/audio`)
  el('song-lyrics').textContent = job.lyrics
  el('song-lyrics').classList.toggle('hidden', !job.lyrics)
  el('btn-new').textContent = job.lyrics ? 'Start a new song' : 'Start a new piece'
  el('btn-song-show').dataset.id = job.id
  el('btn-song-show').dataset.title = job.title
  el('btn-song-show').dataset.wordless = job.lyrics ? '' : 'yes'
  // A reported song is shown to the owner alone, who deletes it or puts it back.
  reportRow('song', listed.find(s => s.id === job.id)?.reported)
  // The person a gift is for sees the heart without asking.
  lyricsCard(job.id, 'song', document.body.classList.contains('gift-mode') ? 'heart' : '', !job.lyrics)
  panel('song')
  loadEarlier()
  cover(job.id)
  own(job)
}

/**
 * Asks for the answers the song was made from. Its maker gets them, and with them the buttons
 * that make it again; anyone else is refused, and sees none of the three.
 */
async function own(job) {
  open = job
  kept = null
  for (const id of MINE) el(id).classList.add('hidden')
  try {
    const res = await fetch(api(`api/songs/${job.id}/answers`), { headers: maker() })
    if (!res.ok) return
    const answersOf = await res.json()
    if (open !== job) return
    kept = answersOf
    for (const id of MINE) el(id).classList.remove('hidden')
    // An instrumental has no lyrics to sing again.
    el('btn-resing').classList.toggle('hidden', !job.lyrics)
  } catch { /* without them the song is still there to play */ }
}

/**
 * The wizard at the page that asks `id` (the first page without one), filled with the open song's
 * answers; an answer it never had keeps its default. Without them (a song still being made) the
 * answers on the page stay.
 */
function again(id) {
  if (kept) {
    answers = { ...DEFAULTS, ...Object.fromEntries(Object.entries(kept).filter(([, v]) => v)) }
    store(ANSWERS_KEY, answers)
  }
  wizard(Math.max(0, pages().findIndex(s => s.id === id)))
}

/**
 * The questions from the first: for a song, for music without words (`kind` INSTRUMENTAL), or for
 * a song from one's own lyrics (OWN).
 */
function begin(kind) {
  if (kind) answers.kind = kind
  else delete answers.kind
  store(ANSWERS_KEY, answers)
  wizard(0)
}

// ── The same lyrics, sung again ──────────────────────────────────────────────

/** A list's options in a select, with `value` chosen; a style typed in is offered as it was typed. */
function pick(id, list, value) {
  const opts = options({ list })
  if (value && !opts.some(o => o.id === value)) opts.unshift({ id: value, label: value })
  el(id).innerHTML = opts.map(o =>
    `<option value="${escHtml(o.id)}"${o.id === value ? ' selected' : ''}>${escHtml(o.label)}</option>`).join('')
}

function openResing() {
  coverRun++
  el('resing-title').value = open.title
  el('resing-lyrics').value = open.lyrics
  pick('resing-style', 'styles', kept.style)
  pick('resing-voice', 'voices', kept.voice)
  pick('resing-tempo', 'tempos', kept.tempo)
  panel('resing')
}

/** Starts a take of the open song with the lyrics on the page: nothing is written, only sung. */
async function resing(e) {
  e.preventDefault()
  from = 'resing'
  const take = {
    title: el('resing-title').value,
    lyrics: el('resing-lyrics').value,
    style: el('resing-style').value,
    voice: el('resing-voice').value,
    tempo: el('resing-tempo').value,
  }
  working({ stage: 'MUSIC', title: take.title, lyrics: take.lyrics })
  try {
    const res = await fetch(api(`api/songs/${open.id}/takes`), {
      method: 'POST',
      headers: await proved(maker({ 'Content-Type': 'application/json' })),
      body: JSON.stringify(take),
    })
    const body = await res.json().catch(() => ({}))
    if (!res.ok) throw new Error(body.error || 'That song couldn’t be sung again. Please try again.')
    store(PENDING_KEY, body.id)
    await poll(body.id)
  } catch (err) {
    failed(err.message)
  }
}

/**
 * Puts the lyrics card on a panel ('song', or 'show' for a gift that plays a slideshow), above its
 * buttons, for this song and with its picture put away; a `kind` draws that picture at once. An
 * instrumental (`wordless`) has no lyrics to draw, and the card stays away.
 */
function lyricsCard(id, where, kind, wordless) {
  const home = el(`panel-${where}`)
  home.insertBefore(el('lyrics-card'), home.lastElementChild)
  el('lyrics-card').classList.toggle('hidden', Boolean(wordless))
  if (wordless) return
  el('lyrics-picture').dataset.id = id
  el('lyrics-picture').classList.add('hidden')
  el('lyrics-picture-download').classList.add('hidden')
  if (kind) lyricsPicture(kind)
}

/** Shows the song's lyrics set in a shape (drawn when asked for), with a link to keep it. */
function lyricsPicture(kind) {
  const url = api(`api/songs/${el('lyrics-picture').dataset.id}/lyrics/${kind}`)
  el('lyrics-picture').src = url
  el('lyrics-picture').classList.remove('hidden')
  el('lyrics-picture-download').href = url
  el('lyrics-picture-download').classList.remove('hidden')
}

/** Shows the song's cover once it is painted: 200 it is there, 202 not yet, anything else none. */
async function cover(id) {
  const mine = ++coverRun
  const url = api(`api/songs/${id}/cover`)
  el('song-cover').classList.add('hidden')
  el('song-cover-note').classList.add('hidden')
  for (let tries = 0; tries < COVER_TRIES && mine === coverRun; tries++) {
    let status = 0
    try { status = (await fetch(url)).status } catch { /* asked again below */ }
    if (mine !== coverRun) return
    if (status === 200) {
      el('song-cover').src = url
      el('song-cover').classList.remove('hidden')
      el('song-cover-note').classList.add('hidden')
      return
    }
    if (status !== 202 && status !== 0) break
    el('song-cover-note').classList.remove('hidden')
    await sleep(COVER_MS)
  }
  if (mine === coverRun) el('song-cover-note').classList.add('hidden')
}

async function openSong(id) {
  try {
    const res = await fetch(api(`api/songs/${id}`))
    if (!res.ok) throw new Error()
    showSong(await res.json())
  } catch {
    showError('That song couldn’t be opened.')
  }
}

async function loadEarlier() {
  let songs = []
  try {
    const res = await fetch(api('api/songs'), { headers: maker() })
    if (res.ok) songs = await res.json()
  } catch { /* the list is a nicety */ }
  listed = songs
  el('earlier-list').innerHTML = songs.map(s =>
    row(s.id, s.title, `${s.instrumental ? 'instrumental' : s.own ? 'own lyrics' : `for ${s.to}`} · ${by(s)}${new Date(s.created).toLocaleDateString()}${reportedMark(s)}`, s.mine)).join('')
  el('earlier').classList.toggle('hidden', !songs.length)
}

function wizard(at) {
  coverRun++
  step = at
  panel('wizard')
  render()
}

/** A new one of the kind on the page, from empty answers. */
function startOver() {
  // Which kind a sung song is, only its list entry says: its answers are its maker's alone.
  const kind = !open.lyrics ? INSTRUMENTAL : listed.find(s => s.id === open.id)?.own ? OWN : ''
  answers = kind ? { ...DEFAULTS, kind } : { ...DEFAULTS }
  store(ANSWERS_KEY, kind ? answers : null)
  wizard(0)
}

// ── Start ────────────────────────────────────────────────────────────────────

export async function start() {
  answers = { ...DEFAULTS, ...load(ANSWERS_KEY) }
  step = 0
  listed = []
  el('maker-name').value = makerName()
  el('maker-name').addEventListener('input', e => setMakerName(e.target.value))
  el('step-form').addEventListener('submit', next)
  el('btn-back').addEventListener('click', back)
  el('answer').addEventListener('input', onInput)
  el('answer').addEventListener('click', onClick)
  open = null
  kept = null
  from = 'wizard'
  el('btn-retake').addEventListener('click', () => again('style'))
  el('btn-change').addEventListener('click', () => again(''))
  el('btn-resing').addEventListener('click', openResing)
  el('btn-resing-back').addEventListener('click', () => panel('song'))
  el('resing-form').addEventListener('submit', resing)
  el('btn-new').addEventListener('click', startOver)
  // The way back above the song, there for everyone: the song stops, as it is no longer on the page.
  el('btn-song-home').addEventListener('click', () => {
    el('song-audio').pause()
    home()
  })
  for (const id of ['btn-lyrics-heart', 'btn-lyrics-spiral']) {
    el(id).addEventListener('click', () => lyricsPicture(el(id).dataset.kind))
  }
  el('btn-song-show').addEventListener('click', e => {
    coverRun++
    const { id, title, wordless } = e.currentTarget.dataset
    openShowForm({ id, title, wordless: Boolean(wordless) })
  })
  el('btn-song-gift').addEventListener('click', () => {
    coverRun++
    const { id, title } = el('btn-song-show').dataset
    openGiftForm({ id, title })
  })
  startGifts({
    song: openSong,
    show: openKept,
    lyrics: (id, wordless) => lyricsCard(id, 'show', 'heart', wordless),
    newShow: song => openShowForm(song),
    back: song => openSong(song.id),
  })
  // A reported song is hidden at once: the page goes back to the lists, which no longer have it.
  reporting('song', 'song', () => `api/songs/${el('btn-song-show').dataset.id}`, () => {
    home()
    loadEarlier()
  })
  el('btn-home-song').addEventListener('click', () => begin(''))
  el('btn-home-tune').addEventListener('click', () => begin(INSTRUMENTAL))
  el('btn-home-own').addEventListener('click', () => begin(OWN))
  // The list of songs says which are instrumentals, for a slideshow that is made again.
  const shows = startShows({
    home, gift: openGiftForm, wordless: id => Boolean(listed.find(s => s.id === id)?.instrumental),
  })
  // A gift's link: the page is the gift, not the wizard.
  const gift = new URLSearchParams(window.location.search).get('gift')
  if (gift) return openGift(linked(gift))
  deleting(el('earlier-list'), 'api/songs', loadEarlier)
  renaming(el('earlier-list'), 'api/songs', loadEarlier)
  el('earlier-list').addEventListener('click', e => {
    const song = e.target.closest('.earlier-song')
    if (song) openSong(song.dataset.id)
  })
  render()
  try {
    const res = await fetch(api('api/choices'))
    if (!res.ok) throw new Error()
    choices = await res.json()
    keeping(choices.keeping)
    visiting(choices.demo)
  } catch {
    showError('The Music Maker isn’t answering. Please reload the page in a minute.')
    return
  }
  await loadEarlier()
  await shows
  // A slideshow's link: the page opens on it.
  const shared = new URLSearchParams(window.location.search).get('show')
  if (shared && !await openKept(linked(shared))) {
    showError('That slideshow isn’t here any more. Ask whoever sent the link for a new one.')
  }
  const pending = load(PENDING_KEY)
  if (pending) {
    working({ stage: 'LYRICS' })
    await poll(pending)
  }
}
