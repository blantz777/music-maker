// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Brian Lantz

// What the song wizard (app.js) and the slideshow pages (show.js) share: the panels, the error
// box, and the "working" panel with its clock.

export const PANELS = ['home', 'wizard', 'working', 'song', 'resing', 'showform', 'show', 'giftform', 'gift']

export const el = id => document.getElementById(id)
export const sleep = ms => new Promise(r => setTimeout(r, ms))

/**
 * A path of this app, from the folder its page is served in: "/api/songs" at the top of a site,
 * "/music/api/songs" behind a reverse proxy that serves the app under "/music/".
 */
export function api(path, base = document.baseURI) {
  const url = new URL(path, base)
  return url.pathname + url.search
}

export function escHtml(s) {
  return String(s)
    .replace(/&/g, '&amp;').replace(/</g, '&lt;')
    .replace(/>/g, '&gt;').replace(/"/g, '&quot;')
}

/**
 * A button of our own that opens Safari's list of AirPlay devices for a player. The icon in
 * Safari's own controls opens nothing on this page, so the page asks for the list itself. The
 * button shows only while Safari says a device is there; no other browser ever says so.
 */
export function airplay(player, button) {
  player.addEventListener('webkitplaybacktargetavailabilitychanged', e =>
    button.classList.toggle('hidden', e.availability !== 'available'))
  button.addEventListener('click', () => player.webkitShowPlaybackTargetPicker())
}

/** "1:05" for 65 seconds. */
export function clock(seconds) {
  return `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, '0')}`
}

// ── The maker: who this browser is, without a sign-in ──────────────────────────────────────────

const MAKER_KEY = 'musicmaker.maker'
const MAKER_NAME = 'musicmaker.makerName'
let ownKey = null

/**
 * This browser's own random key, made once and kept. What the browser makes is stamped with it,
 * and only the browser holding it may rename or delete that.
 */
export function makerKey() {
  try {
    const kept = localStorage.getItem(MAKER_KEY)
    if (kept) return kept
  } catch { /* a browser that keeps nothing has a key for this visit only */ }
  ownKey ||= [...crypto.getRandomValues(new Uint8Array(16))]
    .map(b => b.toString(16).padStart(2, '0')).join('')
  try { localStorage.setItem(MAKER_KEY, ownKey) } catch { /* as above */ }
  return ownKey
}

/** The name shown beside what this browser makes; empty for none. */
export function makerName() {
  try { return localStorage.getItem(MAKER_NAME) || '' } catch { return '' }
}

export function setMakerName(name) {
  try { localStorage.setItem(MAKER_NAME, name) } catch { /* then it is not shown */ }
}

/** "by Ann · " for a listed creation whose maker gave a name. */
export const by = item => item.by ? `by ${item.by} · ` : ''

/** " · reported" for a listed creation the owner is shown although it was reported. */
export const reportedMark = item => item.reported ? ' · reported' : ''

/** The headers that say who is asking, added to `headers`. */
export function maker(headers = {}) {
  return {
    ...headers,
    'X-Maker-Key': makerKey(),
    'X-Maker-Name': encodeURIComponent(makerName().trim()),
  }
}

/**
 * A row of the landing page's lists: the button that opens the item and, when it is the
 * visitor's own (`mine`), one that renames it and one that deletes it (see renaming() and
 * deleting()).
 */
export function row(id, title, sub, mine) {
  const open = `<button type="button" class="earlier-song" data-id="${escHtml(id)}">
      <span>${escHtml(title)}</span>
      <span class="earlier-sub">${escHtml(sub)}</span>
    </button>`
  if (!mine) return `<div class="made-row">${open}</div>`
  return `<div class="made-row">
    ${open}
    <button type="button" class="made-rename" data-tip="Rename" data-id="${escHtml(id)}" data-title="${escHtml(title)}" aria-label="Rename ${escHtml(title)}">✎</button>
    <button type="button" class="made-delete" data-tip="Delete" data-id="${escHtml(id)}" aria-label="Delete ${escHtml(title)}">✕</button>
  </div>`
}

/**
 * Wires a list's delete buttons. The first press asks ("Delete?"), the second deletes the item at
 * `path`/<id> and calls `reload`; pressing another row's button, or anywhere else in the list,
 * takes the question back.
 */
export function deleting(list, path, reload) {
  list.addEventListener('click', async e => {
    const button = e.target.closest('.made-delete')
    const asked = button?.classList.contains('armed')
    for (const b of list.querySelectorAll('.made-delete.armed')) {
      b.classList.remove('armed')
      b.textContent = '✕'
    }
    if (!button) return
    if (!asked) {
      button.classList.add('armed')
      button.textContent = 'Delete?'
      return
    }
    let gone = false
    try {
      const res = await fetch(api(`${path}/${button.dataset.id}`), { method: 'DELETE', headers: maker() })
      gone = res.ok || res.status === 404
    } catch { /* said below */ }
    if (!gone) showError('That couldn’t be deleted. Please try again.')
    await reload()
  })
}

/**
 * Wires a list's rename buttons: asks for the new name, sends it to `path`/<id> and calls
 * `reload`. Cancelling, an empty name or the same name changes nothing.
 */
export function renaming(list, path, reload) {
  list.addEventListener('click', async e => {
    const button = e.target.closest('.made-rename')
    if (!button) return
    const title = (window.prompt('New name', button.dataset.title) || '').trim()
    if (!title || title === button.dataset.title) return
    let renamed = false
    let why = ''
    try {
      const res = await fetch(api(`${path}/${button.dataset.id}`), {
        method: 'PATCH',
        headers: maker({ 'Content-Type': 'application/json' }),
        body: JSON.stringify({ title }),
      })
      renamed = res.ok
      // A name that can't be used here comes back with the reason.
      if (!renamed) why = await said(res)
    } catch { /* said below */ }
    if (!renamed) showError(why || 'That couldn’t be renamed. Please try again.')
    await reload()
  })
}

/** A day as a visitor reads it, e.g. "January 15". */
export const day = instant =>
  new Date(instant).toLocaleDateString('en-US', { month: 'long', day: 'numeric' })

/**
 * Tells a visitor from outside how long what they make is kept, under the lists and under a
 * finished song or slideshow. `keeping` is /api/choices' {hours, giftDays}; at home there is none.
 */
export function keeping(keeping) {
  if (!keeping) return
  for (const p of ['home', 'song', 'show']) {
    const note = document.createElement('div')
    note.className = 'hint keeping'
    note.textContent = `Music Maker is here to try out. What you make is kept for at least ${keeping.hours} ` +
      `hours and may be removed after that; a song sent as a gift is kept for ${keeping.giftDays} days. ` +
      'Until it is deleted, anyone can see and play it.'
    el(`panel-${p}`).append(note)
  }
}

let demo = null

/**
 * What a visitor from outside is told about making things (`demo` is /api/choices' {open, link,
 * left}; at home there is none). At the plain address nothing is made: the page only plays, and
 * says nothing of it (whoever is to make something is given the demo address). On the demo page
 * it says so when the day's share is used up.
 */
export function visiting(given) {
  demo = given || null
  if (!demo || (demo.open && demo.left > 0)) return
  if (!demo.open) {
    document.body.classList.add('view-only')
    return
  }
  const note = document.createElement('div')
  note.className = 'hint demo-note'
  note.textContent = 'The demo has made all it makes today. Please come back tomorrow.'
  el('panel-home').prepend(note)
}

/** How many zero bits a hash starts with. */
function zeroBits(hash) {
  let zeros = 0
  for (const b of hash) {
    if (b !== 0) return zeros + Math.clz32(b) - 24
    zeros += 8
  }
  return zeros
}

/** The work the server asks for: a number whose hash with the challenge starts with `bits` zero bits. */
export async function solve(challenge, bits) {
  const text = new TextEncoder()
  for (let n = 0; ; n++) {
    const answer = `${challenge}:${n}`
    const hash = new Uint8Array(await crypto.subtle.digest('SHA-256', text.encode(answer)))
    if (zeroBits(hash) >= bits) return answer
  }
}

/**
 * `headers` with the answer to a fresh challenge, for a request that starts a song or slideshow
 * from outside: a moment of work, so that a script can't start them as fast as it can ask. At home
 * none is asked for.
 */
export async function proved(headers) {
  if (!demo) return headers
  const res = await fetch(api('api/proof'))
  if (!res.ok) throw new Error('The Music Maker isn’t answering. Please try again in a minute.')
  const { challenge, bits } = await res.json()
  return { ...headers, 'X-Proof': await solve(challenge, bits) }
}

export function panel(name) {
  for (const p of PANELS) el(`panel-${p}`).classList.toggle('hidden', p !== name)
  // An error belongs to the page it came up on.
  el('error-box').classList.add('hidden')
  window.scrollTo(0, 0)
}

export function showError(message) {
  el('error-box').textContent = `⚠ ${message}`
  el('error-box').classList.remove('hidden', 'note')
}

/** Good news in the same place an error would be. */
export function showNote(message) {
  el('error-box').textContent = message
  el('error-box').classList.remove('hidden')
  el('error-box').classList.add('note')
}

/** The sentence a refusal came with, if it came with one. */
async function said(res) {
  const body = await res.json().catch(() => null)
  return body?.error || ''
}

// ── Reporting: "this is about me", "this shouldn't be here" ────────────────────────────────────

/**
 * Shows a creation's report row as it stands: the link that reports it or, for the owner looking
 * at a reported one, that it is reported and the button that puts it back. `name` is 'song',
 * 'show' or 'gift'.
 */
export function reportRow(name, reported) {
  el(`btn-${name}-report`).classList.toggle('hidden', Boolean(reported))
  el(`${name}-reported`).classList.toggle('hidden', !reported)
  el(`btn-${name}-restore`).classList.toggle('hidden', !reported)
}

/**
 * Wires a creation's report row. Anyone may report what is open, and no reason is needed; it is
 * hidden at once, so `gone` leaves its page. `what` names it in a sentence ("song") and `path`
 * gives its address under api/ when asked.
 */
export function reporting(name, what, path, gone) {
  el(`btn-${name}-report`).addEventListener('click', async () => {
    const reason = window.prompt(`Why should this ${what} be removed? You can leave this empty.`)
    if (reason === null) return
    try {
      const res = await fetch(api(`${path()}/report`), {
        method: 'POST',
        headers: maker({ 'Content-Type': 'application/json' }),
        body: JSON.stringify({ reason: reason.trim() }),
      })
      if (res.status === 429) throw new Error(await said(res) || 'Please try again later.')
      if (!res.ok && res.status !== 404) throw new Error(`The ${what} couldn’t be reported. Please try again.`)
      gone()
      showNote(`Thank you. The ${what} is hidden now, and the owner will look at it.`)
    } catch (err) {
      showError(err instanceof TypeError ? 'The Music Maker isn’t answering. Please try again in a minute.' : err.message)
    }
  })
  // The owner puts a reported one back.
  el(`btn-${name}-restore`).addEventListener('click', async () => {
    try {
      const res = await fetch(api(`${path()}/report`), { method: 'DELETE', headers: maker() })
      if (!res.ok && res.status !== 404) throw new Error()
      reportRow(name, false)
      el('error-box').classList.add('hidden')
    } catch {
      showError(`The ${what} couldn’t be put back. Please try again.`)
    }
  })
}

let ticker = null

/** Shows the working panel with this icon, title and note; the clock runs from the first call. */
export function busy(icon, title, note) {
  el('working-icon').textContent = icon
  el('working-title').textContent = title
  el('working-sub').textContent = note
  if (ticker === null) {
    const began = Date.now()
    el('elapsed').textContent = clock(0)
    ticker = setInterval(() => {
      el('elapsed').textContent = clock(Math.round((Date.now() - began) / 1000))
    }, 1000)
    panel('working')
  }
}

/** Stops the working panel's clock. */
export function rest() {
  clearInterval(ticker)
  ticker = null
}
