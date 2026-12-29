// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Brian Lantz

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { $, boot, calls, choose, flush, reply, text, type, visible } from './helpers.js'

const TIMELINE = [
  { slide: 0, start: 0, seconds: 10 },
  { slide: 1, start: 9, seconds: 10 },
  { slide: 2, start: 18, seconds: 10 },
]
const SHOW = {
  id: 'show-1', stage: 'DONE', title: 'Road trip', done: 3, total: 3,
  seconds: 28, slides: 3, fade: 1, timeline: TIMELINE, video: 'NONE',
}
const press = () => $('show-form').dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))

/** Presses Next through the form's pages, then "Make the slideshow"; a page that isn't ready stops it. */
const go = () => {
  for (let i = 0; i < 3; i++) {
    const last = text('btn-show-make') !== 'Next'
    press()
    if (last) break
  }
}

const KEPT = [{ id: 'show-1', title: 'Road trip', slides: 3, mine: true, by: 'Ann', created: '2026-12-10T10:00:00Z' }]
const posted = fetchMock => calls(fetchMock, 'POST', '/api/shows')[0][1].body
const at = t => Object.defineProperty($('show-player'), 'currentTime', { value: t, configurable: true })
const layer = n => $(`show-layer-${n}`)

/** Opens the kept slideshow from the start page's list. */
async function openKept(routes = {}) {
  const booted = await boot({
    'GET /api/shows': reply(KEPT),
    'GET /api/shows/show-1': reply(SHOW),
    ...routes,
  })
  document.querySelector('#shows-list .earlier-song').click()
  await flush()
  return booted
}

beforeEach(() => vi.useFakeTimers())
afterEach(() => vi.useRealTimers())

describe('what is on screen', () => {
  it('is one picture, slowly zoomed in, or out on every second one', async () => {
    const { frame } = await import('../src/show.js')
    expect(frame([], 1, 5)).toEqual([])
    expect(frame(TIMELINE, 1, 0)).toEqual([{ slide: 0, layer: 0, scale: 1, shift: 0, opacity: 1 }])
    expect(frame(TIMELINE, 1, 5)).toEqual([{ slide: 0, layer: 0, scale: 1.05, shift: 0, opacity: 1 }])
    const [second] = frame(TIMELINE, 1, 14)
    expect(second).toMatchObject({ slide: 1, layer: 1, opacity: 1 })
    expect(second.scale).toBeCloseTo(1.05)
    expect(frame(TIMELINE, 1, 10)[0].scale).toBeCloseTo(1.09)
  })

  it('is two pictures while one fades into the next, and stays on the last', async () => {
    const { frame } = await import('../src/show.js')
    const [under, top] = frame(TIMELINE, 1, 9.5)
    expect(under).toMatchObject({ slide: 0, layer: 0, opacity: 1 })
    expect(under.scale).toBeCloseTo(1.095)
    expect(top).toMatchObject({ slide: 1, layer: 1, opacity: 0.5 })
    expect(frame(TIMELINE, 2, 9.5)[1].opacity).toBe(0.25)
    expect(frame(TIMELINE, 1, 9)).toHaveLength(2)
    expect(frame(TIMELINE, 1, 10)).toHaveLength(1)
    expect(frame(TIMELINE, 1, 99)).toEqual([{ slide: 2, layer: 0, scale: 1.1, shift: 0, opacity: 1 }])
    const pans = [{ slide: 0, start: 0, seconds: 10, move: 2 }, { slide: 1, start: 9, seconds: 10, move: 3 }]
    expect(frame(pans, 1, 0)[0]).toMatchObject({ scale: 1.1, shift: 100 * 0.1 / 2.2 })
    expect(frame(pans, 1, 5)[0].shift).toBeCloseTo(0)
    expect(frame(pans, 1, 19)[0].shift).toBeCloseTo(100 * 0.1 / 2.2)
    expect(frame(pans, 1, 10)[0].shift).toBeCloseTo(-0.8 * 100 * 0.1 / 2.2)
    expect(frame(TIMELINE, 1, -1)).toEqual([{ slide: 0, layer: 0, scale: 1, shift: 0, opacity: 1 }])
  })
})

describe('a slideshow of my photos', () => {
  it('needs a recording and photos, then shows progress and plays', async () => {
    const { fetchMock } = await boot({
      'POST /api/shows': reply({ id: 'show-1' }, { status: 202 }),
      'GET /api/shows/show-1': [
        reply({ id: 'show-1', stage: 'AUDIO', done: 0, total: 0 }),
        reply({ id: 'show-1', stage: 'PICTURES', done: 1, total: 3 }),
        reply({ id: 'show-1', stage: 'PICTURES', done: 3, total: 3 }),
        reply(SHOW),
      ],
    })
    $('btn-any-audio').click()
    expect(visible('panel-showform')).toBe(true)
    // The first page: its name, which may be left empty.
    const page = () => ['title', 'song', 'pictures'].filter(p => visible(`show-page-${p}`))
    expect(page()).toEqual(['title'])
    expect(text('show-step-count')).toBe('Question 1 of 3')
    expect($('show-progress-bar').style.width).toBe('33%')
    expect(text('show-question')).toBe('What is the slideshow called?')
    expect(text('show-source')).toContain('name it after the recording')
    expect(document.activeElement).toBe($('show-title'))
    expect(text('btn-show-make')).toBe('Next')
    expect($('btn-show-make').disabled).toBe(false)
    type('show-title', 'Road trip')
    press()

    // The second: the recording.
    expect(page()).toEqual(['song'])
    expect(text('show-step-count')).toBe('Question 2 of 3')
    expect($('show-progress-bar').style.width).toBe('67%')
    expect(text('show-question')).toBe('Which song does it play?')
    expect(text('show-source')).toContain('Any recording')
    expect(visible('show-audio-field')).toBe(true)
    expect($('btn-show-make').disabled).toBe(true)
    press()
    expect(page()).toEqual(['song'])
    const [audio] = choose('show-audio', 'memo.m4a')
    expect($('btn-show-make').disabled).toBe(false)
    press()

    // The third: the pictures, and Back keeps what was answered.
    expect(page()).toEqual(['pictures'])
    expect(text('show-step-count')).toBe('Question 3 of 3')
    expect($('show-progress-bar').style.width).toBe('100%')
    expect(text('show-question')).toBe('Which pictures does it show?')
    expect(text('show-source')).toBe('')
    expect(visible('show-photos-field')).toBe(true)
    expect(visible('show-about-field')).toBe(false)
    expect($('show-mode-photos').classList.contains('selected')).toBe(true)
    expect($('show-mode-paint').classList.contains('selected')).toBe(false)
    expect(text('show-note')).toContain('The photos fill the whole recording')
    expect(text('btn-show-make')).toBe('Make the slideshow')
    expect($('btn-show-make').disabled).toBe(true)
    press()
    expect(calls(fetchMock, 'POST', '/api/shows')).toHaveLength(0)
    $('btn-show-back').click()
    expect(page()).toEqual(['song'])
    expect(text('btn-show-make')).toBe('Next')
    $('btn-show-back').click()
    expect(page()).toEqual(['title'])
    expect($('show-title').value).toBe('Road trip')
    expect(visible('panel-showform')).toBe(true)
    press()
    press()
    const photos = choose('show-photos', 'a.jpg', 'b.jpg', 'c.jpg')
    expect($('btn-show-make').disabled).toBe(false)
    press()
    await flush()

    const form = posted(fetchMock)
    expect(form.get('title')).toBe('Road trip')
    expect(form.get('audio')).toBe(audio)
    expect(form.getAll('photos')).toEqual(photos)
    expect(form.has('songId')).toBe(false)
    expect(form.has('about')).toBe(false)
    expect(visible('panel-working')).toBe(true)
    expect(text('working-title')).toBe('Getting the audio ready…')
    expect(text('working-sub')).toContain('the slideshow will be here')
    expect(visible('working-lyrics-card')).toBe(false)
    expect(JSON.parse(localStorage.getItem('musicmaker.pendingShow'))).toEqual({ id: 'show-1', mode: 'photos' })

    await vi.advanceTimersByTimeAsync(3000)
    expect(text('working-title')).toBe('Getting photo 2 of 3 ready…')
    await vi.advanceTimersByTimeAsync(3000)
    expect(text('working-title')).toBe('Getting photo 3 of 3 ready…')
    await vi.advanceTimersByTimeAsync(3000)

    expect(visible('panel-show')).toBe(true)
    expect(text('show-title-text')).toBe('Road trip')
    expect($('show-player').getAttribute('src')).toBe('/api/shows/show-1/audio')
    expect(layer(0).getAttribute('src')).toBe('/api/shows/show-1/slides/0')
    expect(layer(0).style.opacity).toBe('1')
    expect(layer(1).style.opacity).toBe('0')
    expect(localStorage.getItem('musicmaker.pendingShow')).toBeNull()
    expect(visible('btn-show-video')).toBe(true)
    expect(visible('show-video-link')).toBe(false)
    expect(text('show-video-note')).toBe('')
    const asked = calls(fetchMock, 'GET', '/api/shows/show-1').length
    await vi.advanceTimersByTimeAsync(9000)
    expect(calls(fetchMock, 'GET', '/api/shows/show-1')).toHaveLength(asked)
  })
})

describe('a slideshow of painted pictures', () => {
  it('takes a description for an uploaded recording, or none', async () => {
    const { fetchMock } = await boot({
      'POST /api/shows': reply({ id: 'show-1' }),
      'GET /api/shows/show-1': [reply({ id: 'show-1', stage: 'PICTURES', done: 0, total: 4 }), reply(SHOW)],
    })
    $('btn-any-audio').click()
    choose('show-audio', 'speech.mp3')
    choose('show-photos', 'a.jpg')
    $('show-mode-paint').click()
    expect($('show-mode-paint').classList.contains('selected')).toBe(true)
    expect($('show-mode-photos').classList.contains('selected')).toBe(false)
    expect(visible('show-photos-field')).toBe(false)
    expect(visible('show-about-field')).toBe(true)
    expect(text('show-note')).toContain('from the words heard in the recording')
    expect($('btn-show-make').disabled).toBe(false)
    type('show-about', 'A desert road trip')
    expect($('btn-show-make').disabled).toBe(false)
    go()
    await flush()
    const form = posted(fetchMock)
    expect(form.get('about')).toBe('A desert road trip')
    expect(form.has('photos')).toBe(false)
    expect(text('working-title')).toBe('Painting picture 1 of 4…')
    expect(JSON.parse(localStorage.getItem('musicmaker.pendingShow')).mode).toBe('paint')
    $('show-mode-photos').click()
    expect(visible('show-photos-field')).toBe(true)
  })

  it('listens for the words of a recording', async () => {
    const { fetchMock } = await boot({
      'POST /api/shows': reply({ id: 'show-1' }),
      'GET /api/shows/show-1': [reply({ id: 'show-1', stage: 'WORDS', done: 0, total: 0 }), reply(SHOW)],
    })
    $('btn-any-audio').click()
    $('show-mode-paint').click()
    press()
    expect($('btn-show-make').disabled).toBe(true)
    choose('show-audio', 'song.mp3')
    expect($('btn-show-make').disabled).toBe(false)
    go()
    await flush()
    expect(posted(fetchMock).get('about')).toBe('')
    expect(text('working-title')).toBe('Listening for the words…')
  })

  it('waits its turn behind other painted slideshows', async () => {
    await boot({
      'POST /api/shows': reply({ id: 'show-1' }),
      'GET /api/shows/show-1': [
        reply({ id: 'show-1', stage: 'WAITING', done: 0, total: 0, ahead: 2, wait: 400 }),
        reply({ id: 'show-1', stage: 'WAITING', done: 0, total: 0, ahead: 1, wait: 20 }),
        reply({ id: 'show-1', stage: 'WAITING', done: 0, total: 0, ahead: 1, wait: 95 }),
        reply({ id: 'show-1', stage: 'WAITING', done: 0, total: 0, ahead: 0, wait: 0 }),
        reply(SHOW),
      ],
    })
    $('btn-any-audio').click()
    $('show-mode-paint').click()
    choose('show-audio', 'song.mp3')
    go()
    await flush()
    expect(text('working-title')).toBe('2 slideshows are ahead of yours…')
    expect(text('working-sub')).toContain('Yours starts in about 7 minutes. It’s fine to leave')
    await vi.advanceTimersByTimeAsync(3000)
    expect(text('working-title')).toBe('One slideshow is ahead of yours…')
    expect(text('working-sub')).toContain('Yours starts in about 1 minute. ')
    await vi.advanceTimersByTimeAsync(3000)
    expect(text('working-sub')).toContain('Yours starts in about 2 minutes. ')
    await vi.advanceTimersByTimeAsync(3000)
    expect(text('working-title')).toBe('Getting ready to paint…')
    expect(text('working-sub')).not.toContain('Yours starts')
  })

  it('is painted from the lyrics for a Music Maker song', async () => {
    const { fetchMock } = await boot({
      'GET /api/songs': reply([{ id: 'song-1', title: 'Dana’s Day', to: 'Dana', created: '2026-12-04T10:00:00Z' }]),
      'GET /api/songs/song-1': reply({ id: 'song-1', stage: 'DONE', title: 'Dana’s Day', lyrics: 'la' }),
      'POST /api/shows': reply({ id: 'show-1' }),
      'GET /api/shows/show-1': reply(SHOW),
    })
    document.querySelector('#earlier-list .earlier-song').click()
    await flush()
    $('btn-song-show').click()
    expect(text('show-source')).toBe('For the song “Dana’s Day”.')
    expect($('show-title').value).toBe('Dana’s Day')
    expect(text('show-step-count')).toBe('Question 1 of 2')
    expect($('show-progress-bar').style.width).toBe('50%')
    press()
    expect(visible('show-page-song')).toBe(false)
    expect(visible('show-page-pictures')).toBe(true)
    expect(text('show-step-count')).toBe('Question 2 of 2')
    expect(text('btn-show-make')).toBe('Make the slideshow')
    expect($('btn-show-make').disabled).toBe(true)
    $('show-mode-paint').click()
    expect(visible('show-about-field')).toBe(true)
    expect(text('show-note')).toContain('from the lyrics, and from what you ask for')
    expect($('btn-show-make').disabled).toBe(false)
    type('show-about', 'She has short blond hair')
    go()
    await flush()
    const form = posted(fetchMock)
    expect(form.get('songId')).toBe('song-1')
    expect(form.get('about')).toBe('She has short blond hair')
    expect(form.has('audio')).toBe(false)
    expect(visible('panel-show')).toBe(true)
  })
})

describe('making a kept slideshow again', () => {
  const ASKED = 'GET /api/shows/show-1/answers'
  const PAINTED = { about: 'She has short blond hair', painted: true }

  it('is offered to the slideshow’s maker alone', async () => {
    await openKept({ [ASKED]: reply(PAINTED) })
    expect(visible('btn-show-again')).toBe(true)
    // Someone else's: what it was made with is refused, and there is no button.
    await openKept({ [ASKED]: reply(null, { status: 403 }) })
    expect(visible('btn-show-again')).toBe(false)
    // Nor when it can't be had at all.
    await openKept({ [ASKED]: new Error('offline') })
    expect(visible('btn-show-again')).toBe(false)
  })

  it('asks as the maker, and waits for the answer before it offers', async () => {
    let answer
    const { fetchMock } = await openKept({ [ASKED]: () => new Promise(r => { answer = r }) })
    expect(visible('btn-show-again')).toBe(false)
    expect(calls(fetchMock, 'GET', '/api/shows/show-1/answers')[0][1].headers['X-Maker-Key']).toBeTruthy()
    answer(reply(PAINTED))
    await flush()
    expect(visible('btn-show-again')).toBe(true)
  })

  it('drops an answer that arrives after the slideshow was left', async () => {
    let answer
    await openKept({ [ASKED]: () => new Promise(r => { answer = r }) })
    $('btn-show-home').click()
    answer(reply(PAINTED))
    await flush()
    expect(visible('btn-show-again')).toBe(false)
  })

  it('opens the questions filled in, keeps the recording, and paints it again', async () => {
    const { fetchMock } = await openKept({
      [ASKED]: reply(PAINTED),
      'POST /api/shows': reply({ id: 'show-2' }),
      'GET /api/shows/show-2': reply({ ...SHOW, id: 'show-2', title: 'Road trip, again' }),
      'GET /api/shows/show-2/answers': reply(PAINTED),
    })
    $('btn-show-again').click()
    expect(visible('panel-showform')).toBe(true)
    expect($('show-title').value).toBe('Road trip')
    expect(text('show-source')).toBe('With the recording of “Road trip”. The one you have is kept.')
    // The recording isn't asked for again: two questions, not three.
    expect(text('show-step-count')).toBe('Question 1 of 2')
    type('show-title', 'Road trip, again')
    press()
    expect(visible('show-page-song')).toBe(false)
    expect($('show-mode-paint').classList.contains('selected')).toBe(true)
    expect($('show-about').value).toBe('She has short blond hair')
    // An uploaded recording has no lyrics to paint from.
    expect(text('show-note')).toContain('from the words heard in the recording')
    expect($('btn-show-make').disabled).toBe(false)
    type('show-about', 'She has long red hair')
    go()
    await flush()
    const form = posted(fetchMock)
    expect(form.get('showId')).toBe('show-1')
    expect(form.get('title')).toBe('Road trip, again')
    expect(form.get('about')).toBe('She has long red hair')
    expect(form.has('songId')).toBe(false)
    expect(form.has('audio')).toBe(false)
    expect(form.has('audioUrl')).toBe(false)
    expect(text('show-title-text')).toBe('Road trip, again')
  })

  it('says “the feeling of the music” for an instrumental’s', async () => {
    await openKept({
      'GET /api/songs': reply([{ id: 'song-1', title: 'Morning', to: '', instrumental: true, created: '2026-12-28T10:00:00Z' }]),
      'GET /api/shows/show-1': reply({ ...SHOW, songId: 'song-1' }),
      [ASKED]: reply(PAINTED),
    })
    $('btn-show-again').click()
    press()
    expect(text('show-note')).toContain('from the feeling of the music, and from what you ask for')
  })

  it('opens on photos for a slideshow of photos, and says “lyrics” for a song’s', async () => {
    const { fetchMock } = await openKept({
      'GET /api/shows/show-1': reply({ ...SHOW, songId: 'song-1' }),
      [ASKED]: reply({ about: '', painted: false }),
      'POST /api/shows': reply({ id: 'show-2' }),
      'GET /api/shows/show-2': reply({ ...SHOW, id: 'show-2' }),
    })
    $('btn-show-again').click()
    press()
    expect($('show-mode-photos').classList.contains('selected')).toBe(true)
    expect($('btn-show-make').disabled).toBe(true)
    $('show-mode-paint').click()
    expect($('show-about').value).toBe('')
    expect(text('show-note')).toContain('from the lyrics, and from what you ask for')
    $('show-mode-photos').click()
    choose('show-photos', 'a.jpg', 'b.jpg')
    go()
    await flush()
    const form = posted(fetchMock)
    expect(form.get('showId')).toBe('show-1')
    expect(form.getAll('photos')).toHaveLength(2)
    expect(form.has('about')).toBe(false)
  })
})

describe('a slideshow for a song from a link', () => {
  it('sends the link in place of a file, and goes back to a file', async () => {
    const { fetchMock } = await boot({
      'POST /api/shows': reply({ id: 'show-1' }, { status: 202 }),
      'GET /api/shows/show-1': reply(SHOW),
    })
    $('btn-any-audio').click()
    press()
    expect(visible('show-page-song')).toBe(true)
    expect($('show-from-file').classList.contains('selected')).toBe(true)
    expect(visible('show-link-field')).toBe(false)
    $('show-from-link').click()
    expect($('show-from-link').classList.contains('selected')).toBe(true)
    expect($('show-from-file').classList.contains('selected')).toBe(false)
    expect(visible('show-link-field')).toBe(true)
    expect(visible('show-audio-field')).toBe(false)
    expect($('btn-show-make').disabled).toBe(true)
    type('show-link', '   ')
    expect($('btn-show-make').disabled).toBe(true)
    type('show-link', ' https://example.com/our-song.mp3 ')
    expect($('btn-show-make').disabled).toBe(false)
    $('show-from-file').click()
    expect(visible('show-audio-field')).toBe(true)
    expect($('btn-show-make').disabled).toBe(true)
    $('show-from-link').click()
    choose('show-photos', 'a.jpg')
    go()
    await flush()
    const form = posted(fetchMock)
    expect(form.get('audioUrl')).toBe('https://example.com/our-song.mp3')
    expect(form.has('audio')).toBe(false)
    expect(form.has('songId')).toBe(false)
    expect(visible('panel-show')).toBe(true)
    $('btn-show-home').click()
    $('btn-any-audio').click()
    expect($('show-from-file').classList.contains('selected')).toBe(true)
  })
})

describe('when a slideshow can’t be made', () => {
  const fill = () => {
    $('btn-any-audio').click()
    choose('show-audio', 'memo.m4a')
    choose('show-photos', 'a.jpg')
    go()
  }

  it('shows what the server says, or a general message', async () => {
    await boot({ 'POST /api/shows': reply({ error: 'Please choose at most 40 photos.' }, { status: 400 }) })
    fill()
    await flush()
    expect(visible('panel-showform')).toBe(true)
    expect(text('show-error')).toBe('⚠ Please choose at most 40 photos.')
    expect(visible('show-error')).toBe(true)
    expect($('btn-show-make').disabled).toBe(false)
    $('btn-any-audio').click()
    expect(visible('show-error')).toBe(false)

    await boot({ 'POST /api/shows': reply({}, { status: 500 }) })
    fill()
    await flush()
    expect(text('show-error')).toBe('⚠ Something went wrong. Please try again.')
    expect(visible('show-page-pictures')).toBe(true)
    $('btn-show-back').click()
    expect(visible('show-error')).toBe(false)
  })

  it('goes back to the song’s page when its link is refused', async () => {
    await boot({ 'POST /api/shows': reply({ error: 'That link isn’t on the public internet.' }, { status: 400 }) })
    $('btn-any-audio').click()
    press()
    $('show-from-link').click()
    type('show-link', 'http://10.0.0.1/a.mp3')
    choose('show-photos', 'a.jpg')
    go()
    await flush()
    expect(text('show-error')).toBe('⚠ That link isn’t on the public internet.')
    expect(visible('show-page-song')).toBe(true)
    expect(visible('show-page-pictures')).toBe(false)
    expect(text('show-step-count')).toBe('Question 2 of 3')
    expect($('show-link').value).toBe('http://10.0.0.1/a.mp3')
  })

  it('shows why it failed, or that it is gone', async () => {
    await boot({
      'POST /api/shows': reply({ id: 'show-1' }),
      'GET /api/shows/show-1': reply({ id: 'show-1', stage: 'ERROR', error: 'That audio file couldn’t be read.' }),
    })
    fill()
    await flush()
    expect(text('show-error')).toBe('⚠ That audio file couldn’t be read.')
    expect(localStorage.getItem('musicmaker.pendingShow')).toBeNull()

    await boot({ 'POST /api/shows': reply({ id: 'show-1' }), 'GET /api/shows/show-1': reply({}, { status: 404 }) })
    fill()
    await flush()
    expect(text('show-error')).toBe('⚠ That slideshow is gone. Please make it again.')
  })

  it('keeps asking through a few failed polls, then gives up', async () => {
    const { fetchMock } = await boot({
      'POST /api/shows': reply({ id: 'show-1' }),
      'GET /api/shows/show-1': [
        new Error('offline'), reply({}, { status: 500 }),
        reply({ id: 'show-1', stage: 'PICTURES', done: 0, total: 1 }),
        new Error('offline'),
      ],
    })
    fill()
    await flush()
    await vi.advanceTimersByTimeAsync(3000 * 2)
    expect(text('working-title')).toBe('Getting photo 1 of 1 ready…')
    await vi.advanceTimersByTimeAsync(3000 * 9)
    expect(visible('panel-working')).toBe(true)
    await vi.advanceTimersByTimeAsync(3000)
    expect(text('show-error')).toBe('⚠ The Music Maker stopped answering. Please try again.')
    expect(calls(fetchMock, 'GET', '/api/shows/show-1')).toHaveLength(13)
  })

  it('drops an answer that arrives after the page was left', async () => {
    let hold
    await boot({
      'POST /api/shows': reply({ id: 'show-1' }),
      'GET /api/shows/show-1': () => new Promise(r => { hold = r }),
    })
    fill()
    await flush()
    for (let i = 0; i < 3; i++) $('btn-show-back').click()
    hold(reply(SHOW))
    await flush()
    expect(visible('panel-home')).toBe(true)
    expect(visible('panel-show')).toBe(false)
  })
})

describe('coming back', () => {
  it('picks up a slideshow that was being made when the page was left', async () => {
    localStorage.setItem('musicmaker.pendingShow', JSON.stringify({ id: 'show-1', mode: 'paint' }))
    // The page's start waits for the slideshow, so it isn't awaited before the clock moves.
    const booting = boot({
      'GET /api/shows/show-1': [reply({ id: 'show-1', stage: 'PICTURES', done: 9, total: 8 }), reply(SHOW)],
    })
    await vi.waitFor(() => expect(text('working-title')).toBe('Painting picture 8 of 8…'))
    expect(visible('panel-working')).toBe(true)
    await vi.advanceTimersByTimeAsync(3000)
    await booting
    expect(visible('panel-show')).toBe(true)
  })

  it('does without what the browser won’t keep or can’t read back', async () => {
    localStorage.setItem('musicmaker.pendingShow', '{not json')
    const { fetchMock } = await boot({
      'POST /api/shows': reply({ id: 'show-1' }),
      'GET /api/shows/show-1': reply(SHOW),
    })
    expect(visible('panel-home')).toBe(true)
    vi.spyOn(localStorage, 'setItem').mockImplementation(() => { throw new Error('full') })
    $('btn-any-audio').click()
    choose('show-audio', 'memo.m4a')
    choose('show-photos', 'a.jpg')
    go()
    await flush()
    expect(visible('panel-show')).toBe(true)
    expect(calls(fetchMock, 'POST', '/api/shows')).toHaveLength(1)
  })
})

describe('kept slideshows', () => {
  it('are listed on the landing page, and open', async () => {
    await openKept()
    expect(visible('panel-show')).toBe(true)
    expect(text('show-title-text')).toBe('Road trip')
    $('btn-show-home').click()
    expect(window.HTMLMediaElement.prototype.pause).toHaveBeenCalled()
    expect(visible('panel-home')).toBe(true)
    expect(visible('shows')).toBe(true)
    expect(document.querySelector('#shows-list .earlier-sub').textContent).toContain('3 pictures · by Ann · ')
    $('shows-list').click() // a click between the rows does nothing
    expect(visible('panel-home')).toBe(true)
  })

  it('are deleted after asking', async () => {
    const { fetchMock } = await boot({
      'GET /api/shows': [reply(KEPT), reply([])],
      'DELETE /api/shows/show-1': reply(null, { status: 204 }),
    })
    document.querySelector('#shows-list .made-delete').click()
    expect(visible('panel-home')).toBe(true)
    document.querySelector('#shows-list .made-delete').click()
    await flush()
    expect(calls(fetchMock, 'DELETE', '/api/shows/show-1')).toHaveLength(1)
    expect($('shows-list').children).toHaveLength(0)
    expect(visible('shows')).toBe(false)
  })

  it('are renamed', async () => {
    const ask = vi.spyOn(window, 'prompt').mockReturnValue(' Desert drive ')
    const { fetchMock } = await boot({
      'GET /api/shows': [reply(KEPT), reply([{ ...KEPT[0], title: 'Desert drive' }])],
      'PATCH /api/shows/show-1': reply(null, { status: 204 }),
    })
    document.querySelector('#shows-list .made-rename').click()
    await flush()
    expect(ask).toHaveBeenCalledWith('New name', 'Road trip')
    expect(JSON.parse(calls(fetchMock, 'PATCH', '/api/shows/show-1')[0][1].body)).toEqual({ title: 'Desert drive' })
    expect(document.querySelector('#shows-list .earlier-song span').textContent).toBe('Desert drive')
    expect(visible('panel-home')).toBe(true)
  })

  it('stay on the start page when one can’t be opened or the list fails', async () => {
    await openKept({ 'GET /api/shows/show-1': reply({}, { status: 404 }) })
    expect(visible('panel-home')).toBe(true)
    await openKept({ 'GET /api/shows/show-1': reply({ ...SHOW, stage: 'PICTURES' }) })
    expect(visible('panel-home')).toBe(true)

    await boot({ 'GET /api/shows': new Error('offline') })
    expect($('shows-list').children).toHaveLength(0)
    await boot({ 'GET /api/shows': reply({}, { status: 500 }) })
    expect($('shows-list').children).toHaveLength(0)
    expect(visible('btn-any-audio')).toBe(true)
  })
})

describe('playing', () => {
  it('follows the audio: zoom, the fade between pictures, the newer one on top', async () => {
    await openKept()
    at(5)
    $('show-player').dispatchEvent(new Event('timeupdate'))
    expect(layer(0).style.transform).toBe('scale(1.0500)')
    expect(layer(0).style.zIndex).toBe('2')
    expect(layer(1).style.opacity).toBe('0')
    expect(layer(1).hasAttribute('src')).toBe(false)

    at(9.5)
    $('show-player').dispatchEvent(new Event('seeked'))
    expect(layer(0).style.opacity).toBe('1')
    expect(layer(0).style.zIndex).toBe('1')
    expect(layer(1).getAttribute('src')).toBe('/api/shows/show-1/slides/1')
    expect(layer(1).style.opacity).toBe('0.5')
    expect(layer(1).style.zIndex).toBe('2')

    at(20)
    $('show-player').dispatchEvent(new Event('timeupdate'))
    expect(layer(0).getAttribute('src')).toBe('/api/shows/show-1/slides/2')
    expect(layer(1).style.opacity).toBe('0')
  })

  it('draws every frame while it plays, and stops when it doesn’t', async () => {
    await openKept()
    const player = $('show-player')
    player.dispatchEvent(new Event('play'))
    expect(requestAnimationFrame).toHaveBeenCalledTimes(1)
    expect(cancelAnimationFrame).not.toHaveBeenCalled()
    at(5)
    requestAnimationFrame.mock.calls[0][0]()
    expect(layer(0).style.transform).toBe('scale(1.0500)')
    expect(cancelAnimationFrame).toHaveBeenCalledWith(7)
    player.dispatchEvent(new Event('pause'))
    expect(cancelAnimationFrame).toHaveBeenCalledTimes(2)
    at(8)
    player.dispatchEvent(new Event('ended'))
    expect(cancelAnimationFrame).toHaveBeenCalledTimes(2)
    expect(layer(0).style.transform).toBe('scale(1.0800)')

    player.dispatchEvent(new Event('play'))
    $('btn-show-home').click()
    expect(cancelAnimationFrame).toHaveBeenCalledTimes(3)
    at(5)
    player.dispatchEvent(new Event('timeupdate'))
    expect(layer(0).style.transform).toBe('scale(1.0800)')
    $('btn-show-home').click()
    expect(cancelAnimationFrame).toHaveBeenCalledTimes(3)
  })

  it('starts each slideshow from clean pictures', async () => {
    await openKept()
    at(9.5)
    $('show-player').dispatchEvent(new Event('timeupdate'))
    at(0)
    $('btn-show-home').click()
    document.querySelector('#shows-list .earlier-song').click()
    await flush()
    expect(layer(1).hasAttribute('src')).toBe(false)
    expect(layer(1).dataset.url).toBeUndefined()
    expect(layer(0).getAttribute('src')).toBe('/api/shows/show-1/slides/0')
  })
})

describe('the video', () => {
  const VIDEO = 'POST /api/shows/show-1/video'

  it('is made when asked for, then offered as a download', async () => {
    const { fetchMock } = await openKept({
      [VIDEO]: reply({ video: 'MAKING' }, { status: 202 }),
      'GET /api/shows/show-1': [
        reply(SHOW), reply({ ...SHOW, video: 'MAKING' }), new Error('offline'), reply({ ...SHOW, video: 'READY' }),
      ],
    })
    $('btn-show-video').click()
    await flush()
    expect(calls(fetchMock, 'POST', '/api/shows/show-1/video')[0][1].headers).toEqual({
      'X-Maker-Key': expect.stringMatching(/^[0-9A-Za-z-]{16,100}$/), 'X-Maker-Name': '',
    })
    expect(visible('btn-show-video')).toBe(false)
    expect(text('show-video-note')).toContain('Making the video')
    expect(visible('show-video-link')).toBe(false)
    await vi.advanceTimersByTimeAsync(3000 * 2)
    expect(text('show-video-note')).toContain('Making the video')
    await vi.advanceTimersByTimeAsync(3000)
    expect(visible('show-video-link')).toBe(true)
    expect($('show-video-link').getAttribute('href')).toBe('/api/shows/show-1/video')
    expect(text('show-video-note')).toBe('')
    const asked = fetchMock.mock.calls.length
    await vi.advanceTimersByTimeAsync(9000)
    expect(fetchMock.mock.calls.length).toBe(asked)
  })

  it('says so when it can’t be made, and offers to try again', async () => {
    await openKept({ [VIDEO]: reply({}, { status: 404 }) })
    $('btn-show-video').click()
    await flush()
    expect(text('show-video-note')).toBe('⚠ The video couldn’t be made. Please try again.')
    expect(visible('btn-show-video')).toBe(true)

    await openKept({
      [VIDEO]: reply({ video: 'MAKING' }),
      'GET /api/shows/show-1': [reply(SHOW), reply(SHOW)],
    })
    $('btn-show-video').click()
    await flush()
    await vi.advanceTimersByTimeAsync(3000)
    expect(text('show-video-note')).toContain('couldn’t be made')
    expect(visible('btn-show-video')).toBe(true)

    const { fetchMock } = await openKept({
      [VIDEO]: reply({ video: 'MAKING' }),
      'GET /api/shows/show-1': [reply(SHOW), reply({}, { status: 500 })],
    })
    $('btn-show-video').click()
    await flush()
    await vi.advanceTimersByTimeAsync(3000 * 9)
    expect(text('show-video-note')).toContain('Making the video')
    await vi.advanceTimersByTimeAsync(3000)
    expect(text('show-video-note')).toContain('couldn’t be made')
    expect(calls(fetchMock, 'GET', '/api/shows/show-1')).toHaveLength(11)
  })

  it('is there already, or already being made, when the slideshow opens', async () => {
    await openKept({ 'GET /api/shows/show-1': reply({ ...SHOW, video: 'READY' }) })
    expect(visible('show-video-link')).toBe(true)
    expect(visible('btn-show-video')).toBe(false)

    await openKept({
      'GET /api/shows/show-1': [reply({ ...SHOW, video: 'MAKING' }), reply({ ...SHOW, video: 'READY' })],
    })
    expect(text('show-video-note')).toContain('Making the video')
    await vi.advanceTimersByTimeAsync(3000)
    expect(visible('show-video-link')).toBe(true)
  })

  it('forgets an answer once the slideshow is left', async () => {
    let hold
    await openKept({ [VIDEO]: () => new Promise((_, no) => { hold = no }) })
    $('btn-show-video').click()
    $('btn-show-home').click()
    hold(new Error('offline'))
    await flush()
    expect(text('show-video-note')).toContain('Making the video')

    let answer
    await openKept({
      [VIDEO]: reply({ video: 'MAKING' }),
      'GET /api/shows/show-1': [reply(SHOW), () => new Promise(r => { answer = r })],
    })
    $('btn-show-video').click()
    await flush()
    await vi.advanceTimersByTimeAsync(3000)
    $('btn-show-home').click()
    answer(reply({ ...SHOW, video: 'READY' }))
    await flush()
    expect(visible('show-video-link')).toBe(false)

    await openKept({ [VIDEO]: reply({ video: 'MAKING' }) })
    $('btn-show-video').click()
    await flush()
    $('btn-show-home').click()
    await vi.advanceTimersByTimeAsync(3000)
    expect(visible('show-video-link')).toBe(false)
  })
})

describe('sharing a slideshow', () => {
  afterEach(() => window.history.pushState({}, '', '/'))

  it('gives this page’s link when there is no public address, and copies it', async () => {
    await openKept()
    expect(visible('show-share')).toBe(false)
    expect(visible('btn-show-share')).toBe(true)
    $('btn-show-share').click()
    expect(visible('show-share')).toBe(true)
    expect($('show-share-link').value).toBe(`${window.location.origin}/?show=show-1`)
    expect(text('show-share-hint')).toContain('home network')
    // The slideshow form's own "song from a link" box is another field and stays as it was.
    expect($('show-link').value).toBe('')
    expect(document.querySelectorAll('[id]').length).toBe(new Set([...document.querySelectorAll('[id]')].map(n => n.id)).size)
    const writeText = vi.fn(async () => {})
    Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true })
    $('btn-show-copy').click()
    await flush()
    expect(writeText).toHaveBeenCalledWith(`${window.location.origin}/?show=show-1`)
    expect(text('btn-show-copy')).toBe('Copied ✓')
    // Opening the share card again starts the button over.
    $('btn-show-share').click()
    expect(text('btn-show-copy')).toBe('Copy the link')
  })

  it('gives the public link when the server has one, and says how to copy without a clipboard', async () => {
    await openKept({ 'GET /api/shows/show-1': reply({ ...SHOW, link: 'https://example.com/music/?show=show-1' }) })
    $('btn-show-share').click()
    expect($('show-share-link').value).toBe('https://example.com/music/?show=show-1')
    expect(text('show-share-hint')).toContain('no sign-in is needed')
    Object.defineProperty(navigator, 'clipboard', { value: undefined, configurable: true })
    $('btn-show-copy').click()
    await flush()
    expect(text('btn-show-copy')).toBe('Press ⌘C to copy')
  })

  it('hides the share card when another slideshow is opened', async () => {
    await openKept()
    $('btn-show-share').click()
    $('btn-show-home').click()
    document.querySelector('#shows-list .earlier-song').click()
    await flush()
    expect(visible('show-share')).toBe(false)
  })

  it('has a way back to the start above the slideshow too', async () => {
    await openKept({ 'GET /api/shows/show-1': reply(SHOW) })
    expect($('panel-show').firstElementChild.id).toBe('btn-show-top')
    $('btn-show-top').click()
    expect(visible('panel-show')).toBe(false)
    expect(visible('panel-home')).toBe(true)
  })

  it('opens straight on the slideshow from its link', async () => {
    window.history.pushState({}, '', '/?show=22222222-3333-4444-5555-666666666666')
    await boot({ 'GET /api/shows': reply(KEPT), 'GET /api/shows/22222222-3333-4444-5555-666666666666': reply(SHOW) })
    await flush()
    expect(visible('panel-show')).toBe(true)
    expect(text('show-title-text')).toBe(SHOW.title)
    expect(visible('error-box')).toBe(false)
  })

  it('says so when the linked slideshow is gone or not finished', async () => {
    window.history.pushState({}, '', '/?show=22222222-3333-4444-5555-666666666666')
    await boot({ 'GET /api/shows/22222222-3333-4444-5555-666666666666': reply(null, { status: 404 }) })
    await flush()
    expect(visible('panel-home')).toBe(true)
    expect(text('error-box')).toContain('That slideshow isn’t here any more')
    window.history.pushState({}, '', '/?show=22222222-3333-4444-5555-666666666666')
    await boot({ 'GET /api/shows/22222222-3333-4444-5555-666666666666': reply({ id: 'show-1', stage: 'PICTURES' }) })
    await flush()
    expect(text('error-box')).toContain('That slideshow isn’t here any more')
  })

  it('asks for nothing when the link’s id is not one the server makes', async () => {
    // A link is its sender’s word: "../songs/x" would have the page ask for another address.
    window.history.pushState({}, '', '/?show=..%2Fsongs%2Fx')
    const { fetchMock } = await boot({})
    await flush()
    expect(visible('panel-home')).toBe(true)
    expect(text('error-box')).toContain('That slideshow isn’t here any more')
    expect(fetchMock.mock.calls.some(([url]) => String(url).includes('songs/x'))).toBe(false)
  })
})

describe('reporting a slideshow', () => {
  it('hides it at once and goes back to the lists', async () => {
    vi.spyOn(window, 'prompt').mockReturnValue(' that is me ')
    const { fetchMock } = await openKept({ 'POST /api/shows/show-1/report': reply(null, { status: 204 }) })
    expect(visible('btn-show-report')).toBe(true)
    expect(text('btn-show-report')).toBe('Report or remove this slideshow')
    expect(visible('show-reported')).toBe(false)
    expect(visible('btn-show-restore')).toBe(false)
    expect(document.querySelector('#shows-list .earlier-sub').textContent).not.toContain('reported')
    window.HTMLMediaElement.prototype.pause.mockClear()
    $('btn-show-report').click()
    await flush()
    expect(window.prompt).toHaveBeenCalledWith('Why should this slideshow be removed? You can leave this empty.')
    const sent = calls(fetchMock, 'POST', '/api/shows/show-1/report')
    expect(sent).toHaveLength(1)
    expect(JSON.parse(sent[0][1].body)).toEqual({ reason: 'that is me' })
    // The slideshow stops and the lists are read again: at the start, when it opened, and now.
    expect(window.HTMLMediaElement.prototype.pause).toHaveBeenCalled()
    expect(visible('panel-home')).toBe(true)
    expect(text('error-box')).toBe('Thank you. The slideshow is hidden now, and the owner will look at it.')
    expect($('error-box').classList.contains('note')).toBe(true)
    expect(calls(fetchMock, 'GET', '/api/shows')).toHaveLength(3)
  })

  it('says so when it couldn’t be reported, and stays on the slideshow', async () => {
    vi.spyOn(window, 'prompt').mockReturnValue('')
    await openKept({ 'POST /api/shows/show-1/report': reply(null, { status: 500 }) })
    $('btn-show-report').click()
    await flush()
    expect(text('error-box')).toBe('⚠ The slideshow couldn’t be reported. Please try again.')
    expect(visible('panel-show')).toBe(true)
  })

  it('shows the owner a reported slideshow marked, to delete or put back', async () => {
    const { fetchMock } = await openKept({
      'GET /api/shows': reply([{ ...KEPT[0], reported: true }]),
      'GET /api/shows/show-1': reply({ ...SHOW, reported: true }),
      'DELETE /api/shows/show-1/report': [reply(null, { status: 500 }), reply(null, { status: 204 })],
    })
    expect(document.querySelector('#shows-list .earlier-sub').textContent).toMatch(/^3 pictures · by Ann · .* · reported$/)
    expect(visible('btn-show-report')).toBe(false)
    expect(visible('show-reported')).toBe(true)
    expect(visible('btn-show-restore')).toBe(true)
    $('btn-show-restore').click()
    await flush()
    expect(text('error-box')).toBe('⚠ The slideshow couldn’t be put back. Please try again.')
    $('btn-show-restore').click()
    await flush()
    expect(calls(fetchMock, 'DELETE', '/api/shows/show-1/report')).toHaveLength(2)
    expect(visible('btn-show-restore')).toBe(false)
    expect(visible('show-reported')).toBe(false)
    expect(visible('btn-show-report')).toBe(true)
    expect(visible('panel-show')).toBe(true)
  })
})
