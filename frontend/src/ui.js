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
