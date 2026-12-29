// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Brian Lantz

// Gift pages: a song, alone or with one of its slideshows, behind a link for the person it is
// for. The maker fills in a short form and gets the link; the link (/?gift=<id>) opens on a card
// with who it is for and from and the maker's note, then plays the song or the slideshow.

import { api, day, el, escHtml, maker, panel, reportRow, reporting } from './ui.js'

let hooks = {}
let song = null
let chosen = ''
// The gift page that is open, for its report row.
let opened = ''

/** The page's link for a gift. */
const OPEN_TO_ALL = 'Send them this link. It opens for anyone who has it, wherever they are; no sign-in is needed.'
const HOME_ONLY = 'Send them this link. It opens for anyone who can reach this Music Maker, so for now that ' +
  'means someone on your home network.'

export const giftLink = id => new URL(`?gift=${id}`, document.baseURI).href

// ── Making one ───────────────────────────────────────────────────────────────

/** Opens the form for a song {id, title}; `showId` preselects one of its slideshows. */
export async function openGiftForm(given) {
  song = { id: given.id, title: given.title }
  chosen = given.showId || ''
  el('gift-error').classList.add('hidden')
  el('gift-form').classList.remove('hidden')
  el('gift-made').classList.add('hidden')
  el('gift-song').textContent = `“${song.title}”, on a page of its own for the person it’s for.`
  el('gift-shows').innerHTML = ''
  panel('giftform')
  let shows = []
  try {
    const res = await fetch(api('api/shows'))
    if (res.ok) shows = await res.json()
  } catch { /* the song alone can still be given */ }
  const mine = shows.filter(s => s.songId === song.id)
  if (!mine.some(s => s.id === chosen)) chosen = ''
  const options = [{ id: '', label: 'Just the song' }].concat(mine.map(s => ({
    id: s.id,
    label: `The song with its slideshow “${s.title}” (${s.slides} pictures)`,
  })))
  el('gift-shows').innerHTML = options.map(o =>
    `<button type="button" class="choice${o.id === chosen ? ' selected' : ''}" data-show="${escHtml(o.id)}">${escHtml(o.label)}</button>`).join('')
}

function choose(e) {
  const choice = e.target.closest('.choice')
  if (!choice) return
  chosen = choice.dataset.show
  for (const b of el('gift-shows').querySelectorAll('.choice')) {
    b.classList.toggle('selected', b === choice)
  }
}

async function make(e) {
  e.preventDefault()
  el('gift-error').classList.add('hidden')
  try {
    const res = await fetch(api('api/gifts'), {
      method: 'POST',
      headers: maker({ 'Content-Type': 'application/json' }),
      body: JSON.stringify({
        songId: song.id, showId: chosen, from: el('gift-from').value, note: el('gift-note').value,
      }),
    })
    const body = await res.json()
    if (!res.ok) throw new Error(body.error)
    // The server gives the link when Music Maker has a public address; else it is this page's.
    const link = body.link || giftLink(body.id)
    el('gift-link').value = link
    el('gift-open').href = link
    el('gift-hint').textContent = (body.link ? OPEN_TO_ALL : HOME_ONLY) +
      (body.until ? ` It plays until ${day(body.until)}.` : '')
    el('btn-gift-copy').textContent = 'Copy the link'
    el('gift-form').classList.add('hidden')
    el('gift-made').classList.remove('hidden')
  } catch (err) {
    el('gift-error').textContent = `⚠ ${err.message || 'The gift page couldn’t be made. Please try again.'}`
    el('gift-error').classList.remove('hidden')
  }
}

async function copy() {
  el('gift-link').select()
  try {
    await navigator.clipboard.writeText(el('gift-link').value)
    el('btn-gift-copy').textContent = 'Copied ✓'
  } catch {
    // No clipboard here (an http page on another machine): the link is selected to copy by hand.
    el('btn-gift-copy').textContent = 'Press ⌘C to copy'
  }
}

// ── Opening one ──────────────────────────────────────────────────────────────

/** Shows the gift's card; its button plays the slideshow, or the song when there is none. */
export async function openGift(id) {
  panel('gift')
  opened = id
  let gift = null
  try {
    // No id: a link's that was not one (see linked()); nothing is asked for, and the gift is gone.
    const res = id ? await fetch(api(`api/gifts/${encodeURIComponent(id)}`)) : null
    if (res?.ok) gift = await res.json()
  } catch { /* told below */ }
  el('gift-card').classList.toggle('hidden', !gift)
  el('gift-gone').classList.toggle('hidden', Boolean(gift))
  if (!gift) return
  // An instrumental is for nobody by name: its title stands where the name would.
  document.title = gift.to ? `A song for ${gift.to}` : gift.title
  el('gift-kicker').textContent = gift.to ? 'A song for' : 'Music for you'
  el('gift-to').textContent = gift.to || gift.title
  el('gift-from-line').textContent = gift.from ? `from ${gift.from}` : ''
  el('gift-note-text').textContent = gift.note
  el('gift-note-text').classList.toggle('hidden', !gift.note)
  el('gift-until').textContent = gift.until ? `This gift plays until ${day(gift.until)}.` : ''
  // A reported gift page is shown to the owner alone, who puts it back.
  reportRow('gift', gift.reported)
  el('btn-gift-open').onclick = () => {
    document.body.classList.add('gift-mode')
    el('gift-banner-for').textContent =
      [gift.to ? `For ${gift.to}` : gift.title, gift.from && `from ${gift.from}`].filter(Boolean).join(', ')
    el('gift-banner-note').textContent = gift.note
    el('gift-banner').classList.remove('hidden')
    if (gift.showId) {
      hooks.show(gift.showId)
      // A slideshow has no lyrics on its page: the gift brings their picture along.
      hooks.lyrics(gift.songId, Boolean(gift.instrumental))
    } else hooks.song(gift.songId)
  }
}

// ── Start ────────────────────────────────────────────────────────────────────

/**
 * Wires the gift pages. Hooks: song(id) and show(id) open one to play, lyrics(songId) puts the
 * song's lyrics picture under a slideshow, newShow(song) opens the
 * slideshow form for a song, back(song) returns to the song.
 */
export function startGifts(given) {
  hooks = given
  song = null
  chosen = ''
  opened = ''
  // A reported gift page is hidden at once: its card goes, and the thanks stay.
  reporting('gift', 'gift page', () => `api/gifts/${encodeURIComponent(opened)}`,
    () => el('gift-card').classList.add('hidden'))
  el('gift-form').addEventListener('submit', make)
  el('gift-shows').addEventListener('click', choose)
  el('btn-gift-copy').addEventListener('click', copy)
  el('btn-gift-newshow').addEventListener('click', () => hooks.newShow(song))
  for (const b of ['btn-gift-back', 'btn-gift-done']) {
    el(b).addEventListener('click', () => hooks.back(song))
  }
}
