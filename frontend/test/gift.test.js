// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Brian Lantz

import { afterEach, describe, expect, it, vi } from 'vitest'
import { $, boot, calls, flush, reply, text, type, visible } from './helpers.js'

const SONG = { id: 'song-1', stage: 'DONE', title: 'Dana’s Day', lyrics: '[Verse 1]\nOh Dana' }
const LISTED = [{ id: 'song-1', title: 'Dana’s Day', to: 'Dana', created: '2026-12-11T10:00:00Z' }]
const SHOWS = [
  { id: 'show-1', title: 'Dana’s Day', songId: 'song-1', slides: 4, created: '2026-12-11T10:00:00Z' },
  { id: 'show-2', title: 'Road trip', songId: '', slides: 9, created: '2026-12-10T10:00:00Z' },
]
const SHOW = {
  id: 'show-1', stage: 'DONE', title: 'Dana’s Day', songId: 'song-1', done: 4, total: 4,
  seconds: 28, slides: 3, fade: 1, video: 'NONE',
  timeline: [{ slide: 0, start: 0, seconds: 28, move: 0 }],
}
const GIFT = {
  id: '11111111-2222-3333-4444-555555555555', to: 'Dana', from: 'Brian', note: 'Happy birthday!', title: 'Dana’s Day',
  songId: 'song-1', showId: '',
}
const ROUTES = {
  'GET /api/songs': reply(LISTED),
  'GET /api/songs/song-1': reply(SONG),
  'GET /api/shows': reply(SHOWS),
  'GET /api/shows/show-1': reply(SHOW),
}
const choices = () => [...document.querySelectorAll('#gift-shows .choice')]
const submit = () =>
  $('gift-form').dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))

/** Boots, opens the kept song and its gift form. */
async function giftForm(routes = {}) {
  const page = await boot({ ...ROUTES, ...routes })
  document.querySelector('#earlier-list .earlier-song').click()
  await flush()
  $('btn-song-gift').click()
  await flush()
  return page
}

afterEach(() => {
  window.history.pushState({}, '', '/')
  document.body.classList.remove('gift-mode')
})

describe('sending a song as a gift', () => {
  it('offers the song alone or with one of its own slideshows, and makes the link', async () => {
    const { fetchMock } = await giftForm({ 'POST /api/gifts': reply({ id: '11111111-2222-3333-4444-555555555555' }, { status: 201 }) })
    expect(visible('panel-giftform')).toBe(true)
    expect(text('gift-song')).toContain('“Dana’s Day”')
    expect(choices().map(c => c.textContent)).toEqual([
      'Just the song', 'The song with its slideshow “Dana’s Day” (4 pictures)',
    ])
    expect(choices()[0].classList.contains('selected')).toBe(true)
    $('gift-shows').click() // a click between the choices does nothing
    choices()[1].click()
    expect(choices().map(c => c.classList.contains('selected'))).toEqual([false, true])
    type('gift-from', 'Your brother')
    type('gift-note', 'Happy birthday!')
    submit()
    await flush()
    expect(JSON.parse(calls(fetchMock, 'POST', '/api/gifts')[0][1].body)).toEqual({
      songId: 'song-1', showId: 'show-1', from: 'Your brother', note: 'Happy birthday!',
    })
    expect(calls(fetchMock, 'POST', '/api/gifts')[0][1].headers).toEqual({
      'Content-Type': 'application/json', 'X-Maker-Key': expect.stringMatching(/^[0-9A-Za-z-]{16,100}$/), 'X-Maker-Name': '',
    })
    expect(visible('gift-form')).toBe(false)
    expect(visible('gift-made')).toBe(true)
    expect($('gift-link').value).toBe(`${window.location.origin}/?gift=11111111-2222-3333-4444-555555555555`)
    expect($('gift-open').getAttribute('href')).toBe($('gift-link').value)
    expect(text('gift-hint')).toContain('someone on your home network')
  })

  it('says until when the gift plays when the song was made from outside', async () => {
    await giftForm({
      'POST /api/gifts': reply({ id: '11111111-2222-3333-4444-555555555555', until: '2027-01-15T12:00:00Z' }, { status: 201 }),
    })
    $('gift-form').requestSubmit()
    await flush()
    expect(text('gift-hint')).toMatch(/home network\. It plays until January 15\.$/)
  })

  it('gives the public link when Music Maker has a public address', async () => {
    await giftForm({
      'POST /api/gifts': reply({ id: '11111111-2222-3333-4444-555555555555', link: 'https://example.com/music/?gift=11111111-2222-3333-4444-555555555555' }, { status: 201 }),
    })
    submit()
    await flush()
    expect($('gift-link').value).toBe('https://example.com/music/?gift=11111111-2222-3333-4444-555555555555')
    expect($('gift-open').getAttribute('href')).toBe('https://example.com/music/?gift=11111111-2222-3333-4444-555555555555')
    expect(text('gift-hint')).toBe('Send them this link. It opens for anyone who has it, wherever they are; no sign-in is needed.')
  })

  it('copies the link, or selects it where there is no clipboard', async () => {
    await giftForm({ 'POST /api/gifts': reply({ id: '11111111-2222-3333-4444-555555555555' }, { status: 201 }) })
    submit()
    await flush()
    const writeText = vi.fn(() => Promise.resolve())
    vi.stubGlobal('navigator', { clipboard: { writeText } })
    $('btn-gift-copy').click()
    await flush()
    expect(writeText).toHaveBeenCalledWith($('gift-link').value)
    expect(text('btn-gift-copy')).toBe('Copied ✓')
    vi.stubGlobal('navigator', {})
    $('btn-gift-copy').click()
    await flush()
    expect(text('btn-gift-copy')).toBe('Press ⌘C to copy')
    $('btn-gift-done').click()
    await flush()
    expect(visible('panel-song')).toBe(true)
  })

  it('says why a gift page couldn’t be made', async () => {
    await giftForm({
      'POST /api/gifts': [reply({ error: 'That song is gone.' }, { status: 400 }), new Error('')],
    })
    submit()
    await flush()
    expect(text('gift-error')).toBe('⚠ That song is gone.')
    expect(visible('gift-form')).toBe(true)
    submit()
    await flush()
    expect(text('gift-error')).toBe('⚠ The gift page couldn’t be made. Please try again.')
  })

  it('still gives the song alone when the slideshows can’t be listed', async () => {
    await giftForm({ 'GET /api/shows': [reply(SHOWS), new Error('offline')] })
    expect(choices().map(c => c.textContent)).toEqual(['Just the song'])
    await giftForm({ 'GET /api/shows': [reply(SHOWS), reply({}, { status: 500 })] })
    expect(choices()).toHaveLength(1)
  })

  it('goes back to the song, or on to make a slideshow first', async () => {
    await giftForm()
    $('btn-gift-back').click()
    await flush()
    expect(visible('panel-song')).toBe(true)
    $('btn-song-gift').click()
    await flush()
    $('btn-gift-newshow').click()
    expect(visible('panel-showform')).toBe(true)
  })

  it('is offered on a song’s slideshow, with that slideshow chosen', async () => {
    await boot(ROUTES)
    document.querySelector('#shows-list .earlier-song').click()
    await flush()
    expect(visible('btn-show-gift')).toBe(true)
    $('btn-show-gift').click()
    await flush()
    expect(visible('panel-giftform')).toBe(true)
    expect(choices().map(c => c.classList.contains('selected'))).toEqual([false, true])
  })

  it('is not offered on a slideshow of uploaded audio', async () => {
    await boot({ ...ROUTES, 'GET /api/shows/show-1': reply({ ...SHOW, songId: '' }) })
    document.querySelector('#shows-list .earlier-song').click()
    await flush()
    expect(visible('btn-show-gift')).toBe(false)
  })
})

describe('opening a gift', () => {
  const open = async (gift, routes = {}) => {
    window.history.pushState({}, '', '/?gift=11111111-2222-3333-4444-555555555555')
    const page = await boot({ ...ROUTES, 'GET /api/gifts/11111111-2222-3333-4444-555555555555': gift, ...routes })
    await flush()
    return page
  }

  it('asks for nothing, and says the gift is gone, when the link’s id is not one the server makes', async () => {
    window.history.pushState({}, '', '/?gift=..%2Fsongs%2Fx')
    const { fetchMock } = await boot({ ...ROUTES })
    await flush()
    expect(visible('gift-gone')).toBe(true)
    expect(visible('gift-card')).toBe(false)
    expect(fetchMock.mock.calls.some(([url]) => String(url).includes('songs/x'))).toBe(false)
  })

  it('shows who it is for and from with the note, then plays the song', async () => {
    await open(reply(GIFT))
    expect(visible('panel-gift')).toBe(true)
    expect(visible('panel-wizard')).toBe(false)
    expect(text('gift-to')).toBe('Dana')
    expect(text('gift-kicker')).toBe('A song for')
    expect(text('gift-from-line')).toBe('from Brian')
    expect(text('gift-note-text')).toBe('Happy birthday!')
    expect(visible('gift-gone')).toBe(false)
    expect(document.title).toBe('A song for Dana')
    $('btn-gift-open').click()
    await flush()
    expect(visible('panel-song')).toBe(true)
    expect(text('song-title')).toBe('Dana’s Day')
    expect(document.body.classList.contains('gift-mode')).toBe(true)
    expect(visible('gift-banner')).toBe(true)
    expect(text('gift-banner-for')).toBe('For Dana, from Brian')
    expect(text('gift-banner-note')).toBe('Happy birthday!')
    // The lyrics in a heart are there without asking, and the record is a click away.
    expect($('lyrics-card').parentElement.id).toBe('panel-song')
    expect(visible('lyrics-picture')).toBe(true)
    expect($('lyrics-picture').getAttribute('src')).toBe('/api/songs/song-1/lyrics/heart')
    expect($('lyrics-picture-download').getAttribute('href')).toBe('/api/songs/song-1/lyrics/heart')
    $('btn-lyrics-spiral').click()
    expect($('lyrics-picture').getAttribute('src')).toBe('/api/songs/song-1/lyrics/spiral')
  })

  it('shows an instrumental by its title, since it is for nobody by name', async () => {
    const TUNE = { ...GIFT, to: '', from: '', title: 'Morning on the Lake', instrumental: 'true' }
    await open(reply(TUNE), { 'GET /api/songs/song-1': reply({ ...SONG, title: 'Morning on the Lake', lyrics: '' }) })
    expect(text('gift-to')).toBe('Morning on the Lake')
    expect(text('gift-kicker')).toBe('Music for you')
    expect(text('gift-from-line')).toBe('')
    expect(document.title).toBe('Morning on the Lake')
    $('btn-gift-open').click()
    await flush()
    expect(text('gift-banner-for')).toBe('Morning on the Lake')
    // No lyrics, so no heart of them.
    expect(visible('lyrics-card')).toBe(false)
    expect(visible('song-lyrics')).toBe(false)
  })

  it('says who an instrumental is from, and brings no lyrics picture to its slideshow', async () => {
    await open(reply({ ...GIFT, to: '', title: 'Morning on the Lake', instrumental: 'true', showId: 'show-1' }))
    expect(text('gift-from-line')).toBe('from Brian')
    $('btn-gift-open').click()
    await flush()
    expect(visible('panel-show')).toBe(true)
    expect(text('gift-banner-for')).toBe('Morning on the Lake, from Brian')
    expect(visible('lyrics-card')).toBe(false)
  })

  it('plays the slideshow when the gift has one, and hides an empty note', async () => {
    await open(reply({ ...GIFT, note: '', showId: 'show-1' }))
    expect(visible('gift-note-text')).toBe(false)
    $('btn-gift-open').click()
    await flush()
    expect(visible('panel-show')).toBe(true)
    expect(text('show-title-text')).toBe('Dana’s Day')
    // The song's lyrics picture comes along, under the slideshow and above its buttons.
    expect($('lyrics-card').parentElement.id).toBe('panel-show')
    expect($('lyrics-card').nextElementSibling).toBe($('panel-show').lastElementChild)
    expect($('lyrics-card').nextElementSibling.classList.contains('action-row')).toBe(true)
    expect(visible('lyrics-picture')).toBe(true)
    expect($('lyrics-picture').getAttribute('src')).toBe('/api/songs/song-1/lyrics/heart')
    expect(visible('lyrics-picture-download')).toBe(true)
  })

  it('says until when it plays, or nothing for a gift that stays', async () => {
    const GIFT = { id: '11111111-2222-3333-4444-555555555555', to: 'Dana', from: 'Brian', note: '', title: 'T', songId: 'song-1', showId: '' }
    await boot({ 'GET /api/gifts/11111111-2222-3333-4444-555555555555': [reply({ ...GIFT, until: '2027-01-15T12:00:00Z' }), reply(GIFT)] })
    const { openGift } = await import('../src/gift.js')
    await openGift('11111111-2222-3333-4444-555555555555')
    expect(text('gift-until')).toBe('This gift plays until January 15.')
    await openGift('11111111-2222-3333-4444-555555555555')
    expect(text('gift-until')).toBe('')
  })

  it('says so when the gift is gone or can’t be fetched', async () => {
    await open(reply({}, { status: 404 }))
    expect(visible('gift-card')).toBe(false)
    expect(visible('gift-gone')).toBe(true)
    await open(new Error('offline'))
    expect(visible('gift-gone')).toBe(true)
  })
})

describe('reporting a gift page', () => {
  const open = async (gift, routes = {}) => {
    window.history.pushState({}, '', '/?gift=11111111-2222-3333-4444-555555555555')
    const page = await boot({ ...ROUTES, 'GET /api/gifts/11111111-2222-3333-4444-555555555555': reply(gift), ...routes })
    await flush()
    return page
  }

  it('hides the gift at once and says so', async () => {
    vi.spyOn(window, 'prompt').mockReturnValue(' not for me ')
    const { fetchMock } = await open(GIFT, { 'POST /api/gifts/11111111-2222-3333-4444-555555555555/report': reply(null, { status: 204 }) })
    expect(visible('btn-gift-report')).toBe(true)
    expect(text('btn-gift-report')).toBe('Report or remove this gift page')
    expect(visible('gift-reported')).toBe(false)
    expect(visible('btn-gift-restore')).toBe(false)
    $('btn-gift-report').click()
    await flush()
    expect(window.prompt).toHaveBeenCalledWith('Why should this gift page be removed? You can leave this empty.')
    const sent = calls(fetchMock, 'POST', '/api/gifts/11111111-2222-3333-4444-555555555555/report')
    expect(sent).toHaveLength(1)
    expect(JSON.parse(sent[0][1].body)).toEqual({ reason: 'not for me' })
    expect(visible('gift-card')).toBe(false)
    expect(visible('panel-gift')).toBe(true)
    expect(text('error-box')).toBe('Thank you. The gift page is hidden now, and the owner will look at it.')
    expect($('error-box').classList.contains('note')).toBe(true)
  })

  it('says so when it couldn’t be reported, and keeps the gift on the page', async () => {
    vi.spyOn(window, 'prompt').mockReturnValue('')
    await open(GIFT, { 'POST /api/gifts/11111111-2222-3333-4444-555555555555/report': reply(null, { status: 500 }) })
    $('btn-gift-report').click()
    await flush()
    expect(text('error-box')).toBe('⚠ The gift page couldn’t be reported. Please try again.')
    expect(visible('gift-card')).toBe(true)
  })

  it('shows the owner a reported gift page marked, to put back', async () => {
    const { fetchMock } = await open({ ...GIFT, reported: 'true' }, {
      'DELETE /api/gifts/11111111-2222-3333-4444-555555555555/report': [new TypeError('down'), reply(null, { status: 204 })],
    })
    expect(visible('btn-gift-report')).toBe(false)
    expect(visible('gift-reported')).toBe(true)
    expect(visible('btn-gift-restore')).toBe(true)
    $('btn-gift-restore').click()
    await flush()
    expect(text('error-box')).toBe('⚠ The gift page couldn’t be put back. Please try again.')
    $('btn-gift-restore').click()
    await flush()
    expect(calls(fetchMock, 'DELETE', '/api/gifts/11111111-2222-3333-4444-555555555555/report')).toHaveLength(2)
    expect(visible('btn-gift-restore')).toBe(false)
    expect(visible('gift-reported')).toBe(false)
    expect(visible('btn-gift-report')).toBe(true)
    expect(visible('gift-card')).toBe(true)
  })
})
