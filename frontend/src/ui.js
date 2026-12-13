// What the song wizard (app.js) and the slideshow pages (show.js) share: the panels, the error
// box, and the "working" panel with its clock.

export const PANELS = ['home', 'wizard', 'working', 'song', 'showform', 'show', 'giftform', 'gift']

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
    try {
      const res = await fetch(api(`${path}/${button.dataset.id}`), {
        method: 'PATCH',
        headers: maker({ 'Content-Type': 'application/json' }),
        body: JSON.stringify({ title }),
      })
      renamed = res.ok
    } catch { /* said below */ }
    if (!renamed) showError('That couldn’t be renamed. Please try again.')
    await reload()
  })
}

export function panel(name) {
  for (const p of PANELS) el(`panel-${p}`).classList.toggle('hidden', p !== name)
  // An error belongs to the page it came up on.
  el('error-box').classList.add('hidden')
  window.scrollTo(0, 0)
}

export function showError(message) {
  el('error-box').textContent = `⚠ ${message}`
  el('error-box').classList.remove('hidden')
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
