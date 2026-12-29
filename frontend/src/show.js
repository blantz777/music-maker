// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Brian Lantz

// Slideshows: pictures that slowly zoom and fade into each other while a song (or any uploaded
// recording) plays. The pictures are the user's own photos, or painted for the slideshow. The
// server lays the pictures over the audio (the timeline); the page and the MP4 both follow it.

import {
  api, busy, by, deleting, el, escHtml, maker, panel, proved, renaming, reportRow, reportedMark, reporting, rest, row,
  sleep,
} from './ui.js'

export const PENDING_SHOW_KEY = 'musicmaker.pendingShow'
// Polling: every 3 s; give up after 10 failed polls in a row.
export const SHOW_POLL_MS = 3000
const MAX_FAILURES = 10
// How far a picture is zoomed while it is on screen, as in the MP4.
const ZOOM = 0.1
// How far a fully zoomed picture can slide to either side and still fill the frame, in percent.
const PAN = 100 * ZOOM / (2 * (1 + ZOOM))
const NOTE = 'It’s fine to leave this page; come back and the slideshow will be here.'

let hooks = { home: () => {} }
// What the form's slideshow plays: null for a recording to upload, a Music Maker song {id, title,
// wordless: whether it is an instrumental},
// or a kept slideshow to make again {again: its id, title, lyrics: whether it plays such a song}.
let source = null
let mode = 'photos'
// Where an uploaded slideshow's recording comes from: a 'file', or a 'link' the server downloads.
let from = 'file'
// Which of the form's pages is showing.
let at = 0
let run = 0
let current = null
let animation = null
// What the slideshow on the page was made with ({about, painted}), once its maker was told.
let made = null

function remember(value) {
  try {
    if (value === null) localStorage.removeItem(PENDING_SHOW_KEY)
    else localStorage.setItem(PENDING_SHOW_KEY, JSON.stringify(value))
  } catch { /* private browsing: resume just won't work */ }
}

function pending() {
  try { return JSON.parse(localStorage.getItem(PENDING_SHOW_KEY)) } catch { return null }
}

// ── What is on screen at a moment ────────────────────────────────────────────

/**
 * The pictures on screen `t` seconds in: the segment that has started last, and under it the one
 * before while the new one fades in. Each is {slide, opacity, scale, shift, layer}; layers
 * alternate so a picture keeps its <img> for as long as it is shown. A segment's move says how its
 * picture moves: 0 zooms in, 1 zooms out, 2 pans right and 3 pans left at full zoom (shift is the
 * picture's sideways offset in percent of its width).
 */
export function frame(timeline, fade, t) {
  if (!timeline.length) return []
  let i = 0
  while (i + 1 < timeline.length && timeline[i + 1].start <= t) i++
  const at = n => {
    const s = timeline[n]
    const p = Math.min(1, Math.max(0, (t - s.start) / s.seconds))
    const move = s.move ?? n % 2
    const scale = move === 0 ? 1 + ZOOM * p : move === 1 ? 1 + ZOOM - ZOOM * p : 1 + ZOOM
    const shift = move < 2 ? 0 : (move === 2 ? 1 : -1) * PAN * (1 - 2 * p)
    return { slide: s.slide, layer: n % 2, scale, shift }
  }
  const top = { ...at(i), opacity: i === 0 ? 1 : Math.min(1, (t - timeline[i].start) / fade) }
  return top.opacity < 1 ? [{ ...at(i - 1), opacity: 1 }, top] : [top]
}

function render() {
  if (!current) return
  const shown = frame(current.timeline, current.fade, el('show-player').currentTime || 0)
  for (const layer of [0, 1]) {
    const img = el(`show-layer-${layer}`)
    const pic = shown.find(s => s.layer === layer)
    if (!pic) {
      img.style.opacity = '0'
      continue
    }
    const url = api(`api/shows/${current.id}/slides/${pic.slide}`)
    if (img.dataset.url !== url) {
      img.dataset.url = url
      img.src = url
    }
    img.style.opacity = String(pic.opacity)
    img.style.transform = `scale(${pic.scale.toFixed(4)})` +
      (pic.shift ? ` translateX(${pic.shift.toFixed(3)}%)` : '')
    img.style.zIndex = pic === shown[shown.length - 1] ? '2' : '1'
  }
}

function animate() {
  if (animation !== null) cancelAnimationFrame(animation)
  render()
  animation = requestAnimationFrame(animate)
}

function still() {
  if (animation !== null) cancelAnimationFrame(animation)
  animation = null
  render()
}

// ── The form ─────────────────────────────────────────────────────────────────

const FROM = 'from the words heard in the recording, and from what you ask for'

// The form's pages, one question each, as in the song's questions. A slideshow for a Music Maker
// song has its song already, so it skips that page.
const PAGES = {
  title: {
    question: 'What is the slideshow called?',
    hint: () => !source
      ? 'Leave it empty to name it after the recording.'
      : source.again ? `With the recording of “${source.title}”. The one you have is kept.` : `For the song “${source.title}”.`,
    ready: () => true,
  },
  song: {
    question: 'Which song does it play?',
    hint: () => 'Any recording: a song, a voice memo, a speech.',
    ready: () => from === 'file' ? el('show-audio').files.length > 0 : Boolean(el('show-link').value.trim()),
  },
  pictures: {
    question: 'Which pictures does it show?',
    hint: () => '',
    ready: () => mode === 'paint' || el('show-photos').files.length > 0,
  },
}

const pages = () => source ? ['title', 'pictures'] : ['title', 'song', 'pictures']

function renderForm() {
  const all = pages()
  const page = PAGES[all[at]]
  const last = at === all.length - 1
  el('show-progress-bar').style.width = `${Math.round(((at + 1) / all.length) * 100)}%`
  el('show-step-count').textContent = `Question ${at + 1} of ${all.length}`
  el('show-question').textContent = page.question
  el('show-source').textContent = page.hint()
  for (const name of Object.keys(PAGES)) {
    el(`show-page-${name}`).classList.toggle('hidden', name !== all[at])
  }
  el('show-from-file').classList.toggle('selected', from === 'file')
  el('show-from-link').classList.toggle('selected', from === 'link')
  el('show-audio-field').classList.toggle('hidden', from !== 'file')
  el('show-link-field').classList.toggle('hidden', from !== 'link')
  el('show-mode-photos').classList.toggle('selected', mode === 'photos')
  el('show-mode-paint').classList.toggle('selected', mode === 'paint')
  el('show-photos-field').classList.toggle('hidden', mode !== 'photos')
  el('show-about-field').classList.toggle('hidden', mode !== 'paint')
  el('show-note').textContent = mode === 'photos'
    ? 'The photos fill the whole recording, each fading into the next.'
    : `Pictures are painted ${painted()}, one for ` +
      'about every 20 seconds: up to twelve, a little under a minute each.'
  el('btn-show-make').textContent = last ? 'Make the slideshow' : 'Next'
  el('btn-show-make').disabled = !page.ready()
}

/** What painted pictures go by: a song's lyrics, an instrumental's feeling, a recording's words. */
function painted() {
  if (source && source.wordless) return 'from the feeling of the music, and from what you ask for'
  return source && source.lyrics !== false ? 'from the lyrics, and from what you ask for' : FROM
}

function home() {
  leave()
  hooks.home()
}

/** Back: to the page before, or from the first page to where the form was opened from. */
function backward() {
  if (at === 0) return home()
  at--
  el('show-error').classList.add('hidden')
  renderForm()
}

/** Opens the form: for a Music Maker song ({id, title}), or for an uploaded recording (null). */
export function openShowForm(song) {
  leave()
  source = song
  mode = 'photos'
  from = 'file'
  at = 0
  el('show-form').reset()
  el('show-title').value = song ? song.title : ''
  el('show-error').classList.add('hidden')
  renderForm()
  panel('showform')
  el('show-title').focus()
}

/**
 * Opens the form to make the slideshow on the page again: its recording stays, and the title, the
 * kind of pictures and what was asked of them are filled in from what it was made with.
 */
function openAgain() {
  const { id, title, songId } = current
  const { about, painted } = made
  // A song that is an instrumental has no lyrics for the pictures to go by.
  openShowForm({ again: id, title, lyrics: Boolean(songId), wordless: Boolean(songId && hooks.wordless(songId)) })
  mode = painted ? 'paint' : 'photos'
  el('show-about').value = about
  renderForm()
}

/**
 * Asks what the slideshow on the page was made with. Its maker is told, and gets the button that
 * makes it again; anyone else is refused, and has no such button.
 */
async function own(job) {
  made = null
  el('btn-show-again').classList.add('hidden')
  try {
    const res = await fetch(api(`api/shows/${job.id}/answers`), { headers: maker() })
    if (!res.ok) return
    const answers = await res.json()
    if (current !== job) return
    made = answers
    el('btn-show-again').classList.remove('hidden')
  } catch { /* without them the slideshow still plays */ }
}

/** Back to the form with what went wrong, on the song's page when `song` says it is about that. */
function formError(message, song = false) {
  rest()
  remember(null)
  panel('showform')
  if (song) at = pages().indexOf('song')
  renderForm()
  el('show-error').textContent = `⚠ ${message || 'Something went wrong. Please try again.'}`
  el('show-error').classList.remove('hidden')
}

async function make(e) {
  e.preventDefault()
  const all = pages()
  if (!PAGES[all[at]].ready()) return
  if (at < all.length - 1) {
    at++
    return renderForm()
  }
  const form = new FormData()
  form.append('title', el('show-title').value)
  if (source && source.again) form.append('showId', source.again)
  else if (source) form.append('songId', source.id)
  else if (from === 'link') form.append('audioUrl', el('show-link').value.trim())
  else form.append('audio', el('show-audio').files[0])
  if (mode === 'photos') for (const photo of el('show-photos').files) form.append('photos', photo)
  else form.append('about', el('show-about').value)
  working({ stage: 'AUDIO' })
  try {
    const res = await fetch(api('api/shows'), { method: 'POST', headers: await proved(maker()), body: form })
    const body = await res.json()
    if (!res.ok) return formError(body.error, form.has('audioUrl'))
    remember({ id: body.id, mode })
    await poll(body.id)
  } catch (err) {
    formError(err.message)
  }
}

// ── Making it ────────────────────────────────────────────────────────────────

function working(job) {
  el('working-lyrics-card').classList.add('hidden')
  if (job.stage === 'AUDIO') return busy('🎧', 'Getting the audio ready…', NOTE)
  if (job.stage === 'WAITING') return inLine(job)
  if (job.stage === 'WORDS') return busy('👂', 'Listening for the words…', NOTE)
  const n = `${Math.min(job.done + 1, job.total)} of ${job.total}`
  return mode === 'photos'
    ? busy('🖼️', `Getting photo ${n} ready…`, NOTE)
    : busy('🎨', `Painting picture ${n}…`, NOTE)
}

/** Other slideshows are painted first: how many, and about how long until this one starts. */
function inLine(job) {
  if (!job.ahead) return busy('🎨', 'Getting ready to paint…', NOTE)
  const minutes = Math.max(1, Math.round(job.wait / 60))
  const title = job.ahead === 1
    ? 'One slideshow is ahead of yours…'
    : `${job.ahead} slideshows are ahead of yours…`
  return busy('⏳', title, `Yours starts in about ${minutes} minute${minutes === 1 ? '' : 's'}. ${NOTE}`)
}

/** Asks after the slideshow until it is done or has failed. */
async function poll(id) {
  const mine = ++run
  let failures = 0
  while (mine === run) {
    let job = null
    try {
      const res = await fetch(api(`api/shows/${encodeURIComponent(id)}`))
      if (res.status === 404) return formError('That slideshow is gone. Please make it again.')
      if (res.ok) job = await res.json()
    } catch { /* counted below */ }
    if (mine !== run) return
    if (!job) {
      if (++failures >= MAX_FAILURES) return formError('The Music Maker stopped answering. Please try again.')
    } else if (job.stage === 'DONE') {
      return openShow(job)
    } else if (job.stage === 'ERROR') {
      return formError(job.error)
    } else {
      failures = 0
      working(job)
    }
    await sleep(SHOW_POLL_MS)
  }
}

// ── Playing it ───────────────────────────────────────────────────────────────

function openShow(job) {
  run++
  rest()
  remember(null)
  current = job
  for (const layer of [0, 1]) {
    el(`show-layer-${layer}`).removeAttribute('src')
    delete el(`show-layer-${layer}`).dataset.url
  }
  el('show-title-text').textContent = job.title
  el('show-player').src = api(`api/shows/${job.id}/audio`)
  // Only a Music Maker song has a gift page; uploaded audio has no one it was written for.
  el('btn-show-gift').classList.toggle('hidden', !job.songId)
  el('show-share').classList.add('hidden')
  // A reported slideshow is shown to the owner alone, who deletes it or puts it back.
  reportRow('show', job.reported)
  panel('show')
  render()
  video(job.video)
  if (job.video === 'MAKING') watchVideo(job.id)
  loadShows()
  own(job)
}

/** The video row for a state: READY has the link, MAKING the note, NONE the button. */
function video(state, failed = false) {
  el('btn-show-video').classList.toggle('hidden', state !== 'NONE')
  el('show-video-link').classList.toggle('hidden', state !== 'READY')
  el('show-video-link').href = api(`api/shows/${current.id}/video`)
  el('show-video-note').textContent = state === 'MAKING'
    ? '🎬 Making the video… the download appears here in a minute.'
    : failed ? '⚠ The video couldn’t be made. Please try again.' : ''
}

async function film() {
  const id = current.id
  video('MAKING')
  try {
    const res = await fetch(api(`api/shows/${id}/video`), { method: 'POST', headers: maker() })
    if (!res.ok) throw new Error()
  } catch {
    if (current && current.id === id) video('NONE', true)
    return
  }
  await watchVideo(id)
}

/** Asks after the video until it is there (READY) or has failed (back to NONE). */
async function watchVideo(id) {
  const mine = ++run
  let failures = 0
  while (mine === run) {
    await sleep(SHOW_POLL_MS)
    if (mine !== run) return
    let state = null
    try {
      const res = await fetch(api(`api/shows/${id}`))
      if (res.ok) state = (await res.json()).video
    } catch { /* counted below */ }
    if (mine !== run) return
    if (state === 'READY') return video('READY')
    if (state === 'NONE' || (!state && ++failures >= MAX_FAILURES)) return video('NONE', true)
    if (state) failures = 0
  }
}

export async function openKept(id) {
  try {
    // No id: a link's that was not one (see linked()); nothing is asked for.
    const res = id ? await fetch(api(`api/shows/${encodeURIComponent(id)}`)) : null
    if (!res?.ok) throw new Error()
    const job = await res.json()
    if (job.stage !== 'DONE') throw new Error()
    openShow(job)
    return true
  } catch {
    loadShows()
    return false
  }
}

// ── Sharing it ───────────────────────────────────────────────────────────────

const OPEN_TO_ALL = 'Send this link to anyone. It opens straight on this slideshow, wherever they are; no sign-in is needed.'
const HOME_ONLY = 'Send this link to anyone who can reach this Music Maker; for now that means someone on your home network.'

/** The page's own link for a slideshow, when Music Maker has no public address. */
export const showLink = id => new URL(`?show=${id}`, document.baseURI).href

/** Shows the link that opens the slideshow being played. */
function share() {
  el('show-share-link').value = current.link || showLink(current.id)
  el('show-share-hint').textContent = current.link ? OPEN_TO_ALL : HOME_ONLY
  el('btn-show-copy').textContent = 'Copy the link'
  el('show-share').classList.remove('hidden')
}

async function copyLink() {
  el('show-share-link').select()
  try {
    await navigator.clipboard.writeText(el('show-share-link').value)
    el('btn-show-copy').textContent = 'Copied ✓'
  } catch {
    // No clipboard here (an http page on another machine): the link is selected to copy by hand.
    el('btn-show-copy').textContent = 'Press ⌘C to copy'
  }
}

/** Stops whatever the slideshow pages are doing: polling, playing, animating. */
function leave() {
  run++
  rest()
  el('show-player').pause()
  if (animation !== null) cancelAnimationFrame(animation)
  animation = null
  current = null
}

async function loadShows() {
  let shows = []
  try {
    const res = await fetch(api('api/shows'), { headers: maker() })
    if (res.ok) shows = await res.json()
  } catch { /* the list is a nicety */ }
  el('shows-list').innerHTML = shows.map(s =>
    row(s.id, s.title, `${s.slides} pictures · ${by(s)}${new Date(s.created).toLocaleDateString()}${reportedMark(s)}`, s.mine)).join('')
  el('shows').classList.toggle('hidden', !shows.length)
}

// ── Start ────────────────────────────────────────────────────────────────────

/**
 * Wires the slideshow pages; `home` shows the landing page, `gift` opens the gift form, and
 * `wordless(songId)` says whether a song is an instrumental.
 */
export async function startShows(given) {
  hooks = given
  source = null
  mode = 'photos'
  current = null
  animation = null
  made = null
  el('btn-show-again').addEventListener('click', openAgain)
  el('btn-any-audio').addEventListener('click', () => openShowForm(null))
  el('btn-show-back').addEventListener('click', backward)
  el('btn-show-home').addEventListener('click', home)
  el('btn-show-top').addEventListener('click', home)
  el('show-form').addEventListener('submit', make)
  el('show-form').addEventListener('input', renderForm)
  el('show-form').addEventListener('change', renderForm)
  for (const m of ['photos', 'paint']) {
    el(`show-mode-${m}`).addEventListener('click', () => {
      mode = m
      renderForm()
    })
  }
  for (const f of ['file', 'link']) {
    el(`show-from-${f}`).addEventListener('click', () => {
      from = f
      renderForm()
    })
  }
  deleting(el('shows-list'), 'api/shows', loadShows)
  renaming(el('shows-list'), 'api/shows', loadShows)
  el('shows-list').addEventListener('click', e => {
    const show = e.target.closest('.earlier-song')
    if (show) openKept(show.dataset.id)
  })
  // A reported slideshow is hidden at once: the page goes back to the lists, which no longer
  // have it.
  reporting('show', 'slideshow', () => `api/shows/${current.id}`, () => {
    home()
    loadShows()
  })
  el('btn-show-video').addEventListener('click', film)
  el('btn-show-share').addEventListener('click', share)
  el('btn-show-copy').addEventListener('click', copyLink)
  el('btn-show-gift').addEventListener('click', () => {
    const { songId, title, id } = current
    leave()
    hooks.gift({ id: songId, title, showId: id })
  })
  const player = el('show-player')
  player.addEventListener('play', animate)
  for (const stop of ['pause', 'ended']) player.addEventListener(stop, still)
  for (const moved of ['timeupdate', 'seeked']) player.addEventListener(moved, render)
  await loadShows()
  const waiting = pending()
  if (waiting) {
    mode = waiting.mode
    working({ stage: 'AUDIO' })
    await poll(waiting.id)
  }
}
