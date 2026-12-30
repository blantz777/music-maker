// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Brian Lantz

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { $, CHOICES, boot, calls, flush, next, pick, reply, text, type, visible } from './helpers.js'

const ANSWERS = {
  to: 'Dana', from: 'Brian', occasion: 'Birthday', relationship: 'sister', tone: 'funny',
  style: 'country', voice: 'male', tempo: 'style', length: 'short', teasing: 'none',
}
const saveAnswers = (a = ANSWERS) => localStorage.setItem('musicmaker.answers', JSON.stringify(a))
/** "Another take": the questions from the style on, then the song is made. */
const retake = app => {
  $('btn-retake').click()
  for (let i = app.STEPS.findIndex(s => s.id === 'style'); i < app.STEPS.length; i++) next()
}
/** Next until the last page. */
const toLastPage = app => { for (let i = 1; i < app.STEPS.length; i++) next() }
const DONE = { id: 'song-1', stage: 'DONE', title: 'Dana’s Day', lyrics: '[Verse 1]\nHi Dana' }

beforeEach(() => vi.useFakeTimers())
afterEach(() => vi.useRealTimers())

describe('helpers', () => {
  it('escapes HTML, formats the clock and survives a broken localStorage', async () => {
    const { app } = await boot()
    expect(app.escHtml('<a href="x">&</a>')).toBe('&lt;a href=&quot;x&quot;&gt;&amp;&lt;/a&gt;')
    expect(app.escHtml("it's")).toBe('it&#39;s')
    const { linked } = await import('../src/ui.js')
    expect(linked('0f8fad5b-d9cb-469f-a165-70867728950e')).toBe('0f8fad5b-d9cb-469f-a165-70867728950e')
    for (const not of ['../songs/x', 'g1', '', null, '0F8FAD5B-D9CB-469F-A165-70867728950E']) expect(linked(not)).toBe('')
    expect(app.clock(0)).toBe('0:00')
    expect(app.clock(65)).toBe('1:05')
    app.store('k', { a: 1 })
    expect(app.load('k')).toEqual({ a: 1 })
    app.store('k', null)
    expect(app.load('k')).toBeNull()
    localStorage.setItem('bad', '{not json')
    expect(app.load('bad')).toBeNull()
    vi.spyOn(localStorage, 'setItem').mockImplementation(() => { throw new Error('full') })
    expect(() => app.store('k', 1)).not.toThrow()
  })
})

describe('the players', () => {
  // Safari's AirPlay icon opens its list of devices on a video element, and nothing on an audio one.
  it.each(['song-audio', 'show-player'])('%s is a video element, played in the page', async player => {
    await boot()
    expect($(player).tagName).toBe('VIDEO')
    expect($(player).hasAttribute('playsinline')).toBe(true)
    expect($(player).getAttribute('x-webkit-airplay')).toBe('allow')
  })
})

describe('the questions', () => {
  it('starts on the landing page, which offers a song or a slideshow', async () => {
    await boot()
    expect(visible('panel-home')).toBe(true)
    expect(visible('panel-wizard')).toBe(false)
    expect(visible('earlier')).toBe(false)
    expect(visible('shows')).toBe(false)
    $('btn-any-audio').click()
    expect(visible('panel-showform')).toBe(true)
    $('btn-show-back').click()
    expect(visible('panel-home')).toBe(true)
    $('btn-home-song').click()
    expect(visible('panel-wizard')).toBe(true)
    expect(visible('panel-home')).toBe(false)
  })

  it('asks one question per page, and Back on the first goes to the landing page', async () => {
    const { app } = await boot()
    $('btn-home-song').click()
    expect(text('question')).toBe('Who is the song for?')
    expect(text('step-count')).toBe(`Question 1 of ${app.STEPS.length}`)
    expect($('btn-next').disabled).toBe(true)
    expect(document.activeElement).toBe($('input'))
    $('btn-back').click()
    expect(visible('panel-home')).toBe(true)
    expect(visible('panel-wizard')).toBe(false)
  })

  it('needs a name before Next, keeps answers, and goes back', async () => {
    await boot()
    next()
    expect(text('question')).toBe('Who is the song for?')
    type('input', 'Dana')
    expect($('btn-next').disabled).toBe(false)
    next()
    expect(text('question')).toBe('And who is it from?')
    expect(visible('btn-back')).toBe(true)
    expect(window.scrollTo).toHaveBeenCalledWith(0, 0)
    $('btn-back').click()
    expect($('input').value).toBe('Dana')
    expect(JSON.parse(localStorage.getItem('musicmaker.answers')).to).toBe('Dana')
  })

  it('takes how each name sounds, both optional', async () => {
    saveAnswers({ to: 'Siobhan', from: 'Brian' })
    await boot()
    next(); next()
    expect(text('question')).toBe('Optional: is either name said differently than it’s spelled?')
    expect(text('hint')).toContain('most people leave this page empty')
    expect(document.querySelector('label[for="sounds-to"]').textContent).toBe('Siobhan sounds like')
    expect($('btn-next').disabled).toBe(false)
    expect(text('btn-next')).toBe('Skip')
    type('sounds-to', 'shiv-AWN')
    expect(text('btn-next')).toBe('Next')
    type('sounds-to', '  ')
    expect(text('btn-next')).toBe('Skip')
    type('sounds-to', 'shiv-AWN')
    const saved = JSON.parse(localStorage.getItem('musicmaker.answers'))
    expect(saved.toSoundsLike).toBe('shiv-AWN')
    $('btn-back').click(); next()
    expect($('sounds-to').value).toBe('shiv-AWN')
    expect($('sounds-from').value).toBe('')
  })

  describe('Hear it sung', () => {
    const NOTE = 'hear-note'
    const hearButton = who => document.querySelector(`.hear[data-who="${who}"]`)
    const clip = (extra = {}) => ({ ok: true, status: 200, blob: async () => 'the-clip', ...extra })
    let play

    async function page(route) {
      saveAnswers({ to: 'Siobhan', from: 'Brian' })
      const booted = await boot({ 'POST /api/sounds': route })
      play = vi.fn(async () => {})
      vi.stubGlobal('Audio', vi.fn(function Audio(src) { this.src = src; this.play = play }))
      URL.createObjectURL = vi.fn(() => 'blob:clip')
      next(); next()
      return booted
    }

    it('sings the name as spelled, and says what to do if it is wrong', async () => {
      let answer
      const { fetchMock } = await page(() => new Promise(resolve => { answer = resolve }))
      expect(text(NOTE)).toBe('')
      hearButton('to').click()
      expect(hearButton('to').textContent).toBe('Singing…')
      expect(hearButton('to').disabled).toBe(true)
      expect(hearButton('from').disabled).toBe(true)
      expect(text(NOTE)).toContain('up to a minute the first time')
      answer(clip())
      await flush()
      const post = calls(fetchMock, 'POST', '/api/sounds')[0][1]
      expect(JSON.parse(post.body)).toEqual({ name: 'Siobhan', soundsLike: '' })
      // The server makes nothing for a browser that doesn't say who it is.
      expect(post.headers).toEqual({
        'Content-Type': 'application/json', 'X-Maker-Key': expect.stringMatching(/^[0-9A-Za-z-]{16,100}$/), 'X-Maker-Name': '',
      })
      expect(URL.createObjectURL).toHaveBeenCalledWith('the-clip')
      expect(Audio).toHaveBeenCalledWith('blob:clip')
      expect(play).toHaveBeenCalledTimes(1)
      expect(text(NOTE)).toBe('That was “Siobhan” as the singer reads it. Wrong? Write how it sounds ' +
        'and listen again. A song can still come out a little different.')
      expect(hearButton('to').textContent).toBe('🔊 Hear it sung')
      expect(hearButton('to').disabled).toBe(false)
      expect(hearButton('from').disabled).toBe(false)
      // Listening doesn't answer the page.
      expect(text('btn-next')).toBe('Skip')
    })

    it('sings how it sounds once that is written', async () => {
      const { fetchMock } = await page(clip())
      type('sounds-from', ' BRY-un ')
      hearButton('from').click()
      await flush()
      const post = calls(fetchMock, 'POST', '/api/sounds')[0][1]
      expect(JSON.parse(post.body)).toEqual({ name: 'Brian', soundsLike: 'BRY-un' })
      expect(text(NOTE)).toBe('That was “BRY-un” as the singer reads it. Still wrong? Change how ' +
        'it sounds and listen again. A song can still come out a little different.')
    })

    it('shows a player to press when the browser won’t start the sound itself', async () => {
      await page(clip())
      play.mockRejectedValue(new Error('NotAllowedError'))
      hearButton('to').click()
      await flush()
      expect(text(NOTE)).toContain('Press play to hear “Siobhan” as the singer reads it.')
      expect(Audio.mock.instances[0].controls).toBe(true)
      expect(hearButton('to').disabled).toBe(false)
    })

    it('says why when it can’t be sung', async () => {
      await page([
        reply({ error: 'Someone else is listening to a name right now. Try again in a minute.' }, { status: 429 }),
        reply({}, { status: 502 }),
        new Error('offline'),
      ])
      hearButton('to').click()
      await flush()
      expect(text(NOTE)).toBe('Someone else is listening to a name right now. Try again in a minute.')
      expect(play).not.toHaveBeenCalled()
      expect(hearButton('to').disabled).toBe(false)
      hearButton('to').click()
      await flush()
      expect(text(NOTE)).toBe('It couldn’t be sung just now. Try again.')
      hearButton('to').click()
      await flush()
      expect(text(NOTE)).toBe('It couldn’t be sung just now. Try again.')
    })

    it('leaves the next page alone when the clip arrives after it was left', async () => {
      let answer
      await page(() => new Promise(resolve => { answer = resolve }))
      hearButton('to').click()
      next()
      expect(text('question')).toBe('What’s the occasion?')
      answer(clip())
      await flush()
      expect($(NOTE)).toBeNull()
      expect(text('question')).toBe('What’s the occasion?')
    })
  })

  it('offers choices, or one typed in', async () => {
    saveAnswers({ to: 'Dana', from: 'Brian' })
    await boot()
    next(); next(); next()
    expect(text('question')).toBe('What’s the occasion?')
    expect($('btn-next').disabled).toBe(true)
    $('answer').click() // a click between the buttons does nothing
    pick('Wedding')
    expect(document.querySelector('.choice.selected').textContent).toBe('Wedding')
    expect($('input').value).toBe('')
    expect(document.activeElement).toBe($('btn-next'))
    type('input', 'Bar mitzvah')
    expect(document.querySelector('.choice.selected')).toBeNull()
    next()
    expect(text('question')).toBe('Who is Dana to you?')
    expect([...document.querySelectorAll('#answer .choice')].map(b => b.textContent))
      .toEqual(['My sister', 'My friend'])
    $('btn-back').click()
    expect($('input').value).toBe('Bar mitzvah')
  })

  it('preselects the tempo and length, and has no typed option where none is offered', async () => {
    saveAnswers()
    const { app } = await boot()
    toLastPage(app)
    expect(text('question')).toBe('What should the cover show?')
    expect($('btn-next').textContent).toBe('🎵 Make my song')
    expect($('btn-next').disabled).toBe(false)
    $('btn-back').click()
    expect(text('question')).toBe('How long?')
    expect(document.querySelector('.choice.selected').textContent).toBe('Short')
    expect($('input')).toBeNull()
    expect($('btn-next').textContent).toBe('Next')
    expect(text('hint')).toContain('Short songs')
  })

  it('shows no choices when a list is missing', async () => {
    saveAnswers({ to: 'Dana', from: 'Brian' })
    const { app } = await boot({ 'GET /api/choices': reply({}) })
    expect(app.options(app.STEPS[3])).toEqual([])
  })

  it('says so when the choices cannot be loaded', async () => {
    await boot({ 'GET /api/choices': reply({}, { status: 500 }) })
    expect(text('error-box')).toContain('isn’t answering')
    await boot({ 'GET /api/choices': new Error('offline') })
    expect(visible('error-box')).toBe(true)
  })
})

describe('making a song', () => {
  it('posts the answers, shows progress and the lyrics, then the song', async () => {
    saveAnswers()
    const { app, fetchMock } = await boot({
      'POST /api/songs': reply({ id: 'song-1' }, { status: 202 }),
      'GET /api/songs/song-1': [
        reply({ id: 'song-1', stage: 'LYRICS' }),
        reply({ id: 'song-1', stage: 'MUSIC', title: 'Dana’s Day', lyrics: '[Verse 1]\nHi Dana' }),
        reply(DONE),
      ],
      'GET /api/songs': reply([{ id: 'song-1', title: 'Dana’s Day', to: 'Dana', created: '2026-12-04T10:00:00Z' }]),
    })
    toLastPage(app)
    next()
    await flush()
    expect(visible('panel-working')).toBe(true)
    expect(text('working-title')).toBe('Writing the lyrics…')
    expect(text('working-sub')).toContain('A song takes a couple of minutes')
    expect(visible('working-lyrics-card')).toBe(false)
    expect(JSON.parse(fetchMock.mock.calls.find(c => c[1]?.method === 'POST')[1].body)).toEqual(ANSWERS)
    expect(localStorage.getItem('musicmaker.pendingSong')).toBe('"song-1"')

    await vi.advanceTimersByTimeAsync(app.POLL_MS)
    expect(text('working-title')).toBe('Singing your song…')
    expect(text('working-song-title')).toBe('Dana’s Day')
    expect(text('working-lyrics')).toBe('[Verse 1]\nHi Dana')
    expect(text('elapsed')).toBe('0:03')

    await vi.advanceTimersByTimeAsync(app.POLL_MS)
    expect(visible('panel-song')).toBe(true)
    expect(text('song-title')).toBe('Dana’s Day')
    expect($('song-audio').getAttribute('src')).toBe('/api/songs/song-1/audio')
    expect($('song-download').getAttribute('href')).toBe('/api/songs/song-1/audio')
    expect(text('song-lyrics')).toBe('[Verse 1]\nHi Dana')
    expect(localStorage.getItem('musicmaker.pendingSong')).toBeNull()
    const polls = fetchMock.mock.calls.length
    await vi.advanceTimersByTimeAsync(app.POLL_MS * 3)
    expect(fetchMock.mock.calls.length).toBe(polls)
  })

  it('goes back to the questions with the reason when the song fails', async () => {
    saveAnswers()
    const { app } = await boot({
      'POST /api/songs': reply({ id: 'song-1' }),
      'GET /api/songs/song-1': reply({ id: 'song-1', stage: 'ERROR', error: 'The music model isn’t answering.' }),
    })
    toLastPage(app)
    next()
    await flush()
    expect(visible('panel-wizard')).toBe(true)
    expect(text('error-box')).toBe('⚠ The music model isn’t answering.')
    expect(text('question')).toBe('What should the cover show?')
  })

  it('shows what the server says when it refuses the answers, or a general message', async () => {
    saveAnswers()
    let booted = await boot({ 'POST /api/songs': reply({ error: 'Please say who the song is for.' }, { status: 400 }) })
    toLastPage(booted.app)
    next()
    await flush()
    expect(text('error-box')).toBe('⚠ Please say who the song is for.')

    booted = await boot({ 'POST /api/songs': reply({}, { status: 500 }) })
    toLastPage(booted.app)
    next()
    await flush()
    expect(text('error-box')).toBe('⚠ Something went wrong. Please try again.')
  })

  it('keeps asking through a few failed polls, then gives up', async () => {
    saveAnswers()
    const { app } = await boot({
      'POST /api/songs': reply({ id: 'song-1' }),
      'GET /api/songs/song-1': [new Error('offline'), reply({}, { status: 502 }), reply({ id: 'song-1', stage: 'MUSIC' }), new Error('offline')],
    })
    toLastPage(app)
    next()
    await vi.advanceTimersByTimeAsync(app.POLL_MS * 2)
    expect(text('working-title')).toBe('Singing your song…')
    await vi.advanceTimersByTimeAsync(app.POLL_MS * 10)
    expect(visible('panel-wizard')).toBe(true)
    expect(text('error-box')).toContain('stopped answering')
  })

  it('says so when the song is gone', async () => {
    saveAnswers()
    const { app } = await boot({
      'POST /api/songs': reply({ id: 'song-1' }),
      'GET /api/songs/song-1': reply({}, { status: 404 }),
    })
    toLastPage(app)
    next()
    await flush()
    expect(text('error-box')).toContain('That song is gone')
  })

  it('picks up a song that was being made when the page was left', async () => {
    saveAnswers()
    localStorage.setItem('musicmaker.pendingSong', '"song-1"')
    await boot({ 'GET /api/songs/song-1': reply(DONE) })
    expect(visible('panel-song')).toBe(true)
  })

  it('makes another take, changes answers, or starts over', async () => {
    saveAnswers()
    const { app, fetchMock } = await boot({
      'POST /api/songs': [reply({ id: 'song-1' }), reply({ id: 'song-2' })],
      'GET /api/songs/song-1': reply(DONE),
      'GET /api/songs/song-2': reply({ ...DONE, id: 'song-2', title: 'Take Two' }),
    })
    toLastPage(app)
    next()
    await flush()
    expect(text('song-title')).toBe('Dana’s Day')

    retake(app)
    await flush()
    expect(text('song-title')).toBe('Take Two')
    expect(fetchMock.mock.calls.filter(c => c[1]?.method === 'POST')).toHaveLength(2)

    $('btn-change').click()
    expect(visible('panel-wizard')).toBe(true)
    expect(text('question')).toBe('Who is the song for?')
    expect($('input').value).toBe('Dana')

    $('btn-new').click()
    expect($('input').value).toBe('')
    expect(localStorage.getItem('musicmaker.answers')).toBeNull()
  })

  it('stops polling an old song once a new one is under way', async () => {
    saveAnswers()
    const { app, fetchMock } = await boot({
      'POST /api/songs': [reply({ id: 'song-1' }), reply({ id: 'song-2' })],
      'GET /api/songs/song-1': reply({ id: 'song-1', stage: 'MUSIC' }),
      'GET /api/songs/song-2': reply({ id: 'song-2', stage: 'MUSIC' }),
    })
    toLastPage(app)
    next()
    await flush()
    next() // asked for again while the first is still being made
    await flush()
    fetchMock.mockClear()
    await vi.advanceTimersByTimeAsync(app.POLL_MS)
    expect(fetchMock.mock.calls.map(c => c[0])).toEqual(['/api/songs/song-2'])
  })

  it('drops an answer that arrives after its song was replaced', async () => {
    saveAnswers()
    let answerOld
    const { app } = await boot({
      'POST /api/songs': [reply({ id: 'song-1' }), reply({ id: 'song-2' })],
      'GET /api/songs/song-1': () => new Promise(r => { answerOld = r }),
      'GET /api/songs/song-2': reply({ id: 'song-2', stage: 'MUSIC', title: 'Take Two' }),
    })
    toLastPage(app)
    next()
    await flush()
    next() // asked for again while the first is still being made
    await flush()
    answerOld(reply(DONE))
    await flush()
    expect(visible('panel-working')).toBe(true)
    expect(text('working-song-title')).toBe('Take Two')
  })
})

describe('making a kept song again', () => {
  const LIST = [{ id: 'song-1', title: 'Dana’s Day', to: 'Dana', mine: true, created: '2026-12-04T10:00:00Z' }]
  const KEPT = { ...ANSWERS, style: 'sea shanty', tempo: 'slow', teasing: '', cover: '', howMet: 'In Ohio' }
  const ASKED = '/api/songs/song-1/answers'
  const MINE = ['btn-retake', 'btn-resing', 'btn-change']
  /** The page on an earlier song, opened from the list by a browser that has typed nothing. */
  const opened = async (routes = {}) => {
    const booted = await boot({
      'GET /api/songs': reply(LIST), 'GET /api/songs/song-1': reply(DONE), [`GET ${ASKED}`]: reply(KEPT), ...routes,
    })
    document.querySelector('.earlier-song span').click()
    await flush()
    return booted
  }
  const body = (fetchMock, url) => JSON.parse(calls(fetchMock, 'POST', url).at(-1)[1].body)

  it('offers it to the song’s maker alone', async () => {
    await opened()
    for (const id of MINE) expect(visible(id)).toBe(true)
    // Someone else's song: the answers are refused, and none of the three is there.
    await opened({ [`GET ${ASKED}`]: reply(null, { status: 403 }) })
    for (const id of MINE) expect(visible(id)).toBe(false)
    expect(visible('btn-new')).toBe(true)
    // Nor when the answers can't be had at all.
    await opened({ [`GET ${ASKED}`]: new Error('offline') })
    for (const id of MINE) expect(visible(id)).toBe(false)
  })

  it('asks for the answers as the maker, and hides the buttons until they are there', async () => {
    let answer
    const { fetchMock } = await opened({ [`GET ${ASKED}`]: () => new Promise(r => { answer = r }) })
    for (const id of MINE) expect(visible(id)).toBe(false)
    expect(calls(fetchMock, 'GET', ASKED)[0][1].headers['X-Maker-Key']).toBeTruthy()
    answer(reply(KEPT))
    await flush()
    for (const id of MINE) expect(visible(id)).toBe(true)
  })

  it('drops answers that arrive after another song was opened', async () => {
    let answer
    const { fetchMock } = await opened({
      'GET /api/songs': reply([...LIST, { ...LIST[0], id: 'song-2' }]),
      'GET /api/songs/song-2': reply({ ...DONE, id: 'song-2' }),
      'GET /api/songs/song-2/answers': reply({ ...KEPT, to: 'Zed' }),
      [`GET ${ASKED}`]: () => new Promise(r => { answer = r }),
    })
    document.querySelectorAll('.earlier-song')[1].click()
    await flush()
    answer(reply(KEPT))
    await flush()
    $('btn-change').click()
    expect($('input').value).toBe('Zed')
    expect(calls(fetchMock, 'GET', ASKED)).toHaveLength(1)
  })

  it('“Change my answers” opens the first question with the song’s answers filled in', async () => {
    saveAnswers({ to: 'Somebody', from: 'Else' })
    await opened()
    $('btn-change').click()
    expect(visible('panel-wizard')).toBe(true)
    expect(text('question')).toBe('Who is the song for?')
    expect($('input').value).toBe('Dana')
    // They are the page's answers from here on: a reload carries on with them.
    const saved = JSON.parse(localStorage.getItem('musicmaker.answers'))
    expect(saved).toMatchObject({ to: 'Dana', from: 'Brian', howMet: 'In Ohio', style: 'sea shanty' })
    // An answer the song never had keeps its default, and an empty one isn't carried over.
    expect(saved.teasing).toBe('none')
    expect(saved).not.toHaveProperty('cover')
  })

  it('“Another take” opens at the style, with the story as it was, and makes a new song', async () => {
    const { app, fetchMock } = await opened({
      'POST /api/songs': reply({ id: 'song-2' }),
      'GET /api/songs/song-2': reply({ ...DONE, id: 'song-2', title: 'Take Two' }),
      'GET /api/songs/song-2/answers': reply(KEPT),
    })
    $('btn-retake').click()
    expect(text('question')).toBe('What style of music?')
    expect($('input').value).toBe('sea shanty')
    pick('Pop')
    for (let i = app.STEPS.findIndex(s => s.id === 'style'); i < app.STEPS.length; i++) next()
    await flush()
    expect(body(fetchMock, '/api/songs')).toMatchObject({ to: 'Dana', howMet: 'In Ohio', style: 'pop', tempo: 'slow' })
    expect(text('song-title')).toBe('Take Two')
  })

  it('“Same lyrics, new music” shows the lyrics to change and how it sounds', async () => {
    await opened()
    $('btn-resing').click()
    expect(visible('panel-resing')).toBe(true)
    expect($('resing-title').value).toBe('Dana’s Day')
    expect($('resing-lyrics').value).toBe('[Verse 1]\nHi Dana')
    // A style that was typed in is offered as it was typed, before the listed ones.
    expect([...$('resing-style').options].map(o => o.value)).toEqual(['sea shanty', 'country', 'pop'])
    expect($('resing-style').value).toBe('sea shanty')
    expect($('resing-voice').value).toBe('male')
    expect([...$('resing-voice').options].map(o => o.textContent)).toEqual(['A woman’s voice', 'A man’s voice'])
    expect($('resing-tempo').value).toBe('slow')
    $('btn-resing-back').click()
    expect(visible('panel-song')).toBe(true)
  })

  it('sings the changed lyrics as a new song, and nothing is written', async () => {
    const { fetchMock } = await opened({
      [`GET ${ASKED}`]: reply({ ...KEPT, style: 'country' }),
      'POST /api/songs/song-1/takes': reply({ id: 'song-2' }),
      'GET /api/songs/song-2': [
        reply({ id: 'song-2', stage: 'MUSIC', title: 'Dana’s Big Day', lyrics: '[Verse 1]\nHello Dana' }),
        reply({ id: 'song-2', stage: 'DONE', title: 'Dana’s Big Day', lyrics: '[Verse 1]\nHello Dana' }),
      ],
      'GET /api/songs/song-2/answers': reply(KEPT),
    })
    $('btn-resing').click()
    expect([...$('resing-style').options].map(o => o.value)).toEqual(['country', 'pop'])
    $('resing-title').value = 'Dana’s Big Day'
    $('resing-lyrics').value = '[Verse 1]\nHello Dana'
    $('resing-style').value = 'pop'
    $('resing-voice').value = 'female'
    $('resing-form').dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))
    // The page says it is being sung, with the lyrics as they were sent.
    expect(visible('panel-working')).toBe(true)
    expect(text('working-title')).toBe('Singing your song…')
    expect(text('working-lyrics')).toBe('[Verse 1]\nHello Dana')
    await flush()
    expect(body(fetchMock, '/api/songs/song-1/takes')).toEqual({
      title: 'Dana’s Big Day', lyrics: '[Verse 1]\nHello Dana', style: 'pop', voice: 'female', tempo: 'slow',
    })
    expect(calls(fetchMock, 'POST', '/api/songs')).toHaveLength(0)
    expect(localStorage.getItem('musicmaker.pendingSong')).toBe('"song-2"')
    await vi.advanceTimersByTimeAsync(3000)
    expect(visible('panel-song')).toBe(true)
    expect(text('song-title')).toBe('Dana’s Big Day')
  })

  it('comes back to the lyrics when the take is refused or fails', async () => {
    const send = () => $('resing-form').dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))
    await opened({ 'POST /api/songs/song-1/takes': reply({ error: 'Those words can’t be used here.' }, { status: 400 }) })
    $('btn-resing').click()
    $('resing-lyrics').value = 'changed'
    send()
    await flush()
    expect(visible('panel-resing')).toBe(true)
    expect(text('error-box')).toContain('Those words can’t be used here.')
    expect($('resing-lyrics').value).toBe('changed')

    // A refusal that says nothing (someone else's song, or it is gone).
    await opened({ 'POST /api/songs/song-1/takes': reply(new Error('no body'), { status: 403 }) })
    $('btn-resing').click()
    send()
    await flush()
    expect(visible('panel-resing')).toBe(true)
    expect(text('error-box')).toContain('That song couldn’t be sung again.')

    // The singing itself fails: back to the lyrics, not to the questions.
    await opened({
      'POST /api/songs/song-1/takes': reply({ id: 'song-2' }),
      'GET /api/songs/song-2': reply({ id: 'song-2', stage: 'ERROR', error: 'The music model isn’t answering just now.' }),
    })
    $('btn-resing').click()
    send()
    await flush()
    expect(visible('panel-resing')).toBe(true)
    expect(visible('panel-wizard')).toBe(false)
    expect(text('error-box')).toContain('The music model isn’t answering just now.')
  })
})

describe('earlier songs', () => {
  const LIST = [{ id: 'song-1', title: 'Dana’s <Day>', to: 'Dana', mine: true, created: '2026-12-04T10:00:00Z' }]

  it('lists them on the landing page and opens one', async () => {
    await boot({ 'GET /api/songs': reply(LIST), 'GET /api/songs/song-1': reply(DONE) })
    expect(visible('earlier')).toBe(true)
    expect(document.querySelector('.earlier-song span').textContent).toBe('Dana’s <Day>')
    expect(document.querySelector('.earlier-sub').textContent).toContain('for Dana')
    $('earlier-list').click() // between the songs: nothing
    expect(visible('panel-home')).toBe(true)
    document.querySelector('.earlier-song span').click()
    await flush()
    expect(visible('panel-song')).toBe(true)
    expect(text('song-title')).toBe('Dana’s Day')
  })

  it('has a way back to the start above the song, which stops it', async () => {
    await boot({ 'GET /api/songs': reply(LIST), 'GET /api/songs/song-1': reply(DONE) })
    document.querySelector('.earlier-song span').click()
    await flush()
    expect($('panel-song').firstElementChild.id).toBe('btn-song-home')
    $('btn-song-home').click()
    expect($('song-audio').pause).toHaveBeenCalledTimes(1)
    expect(visible('panel-song')).toBe(false)
    expect(visible('panel-home')).toBe(true)
  })

  it('deletes one after asking, and takes the question back on a press elsewhere', async () => {
    const { fetchMock } = await boot({
      'GET /api/songs': [reply(LIST), reply([])],
      'DELETE /api/songs/song-1': reply(null, { status: 204 }),
    })
    const button = () => document.querySelector('#earlier-list .made-delete')
    expect(button().getAttribute('aria-label')).toBe('Delete Dana’s <Day>')
    expect(button().dataset.tip).toBe('Delete')
    expect(document.querySelector('#earlier-list .made-rename').dataset.tip).toBe('Rename')
    button().click()
    expect(button().textContent).toBe('Delete?')
    expect(button().classList.contains('armed')).toBe(true)
    expect(visible('panel-home')).toBe(true)
    $('earlier-list').click()
    expect(button().textContent).toBe('✕')
    expect(button().classList.contains('armed')).toBe(false)
    expect(calls(fetchMock, 'DELETE', '/api/songs/song-1')).toHaveLength(0)
    button().click()
    button().click()
    await flush()
    expect(calls(fetchMock, 'DELETE', '/api/songs/song-1')).toHaveLength(1)
    expect(document.querySelectorAll('.earlier-song')).toHaveLength(0)
    expect(visible('earlier')).toBe(false)
    expect(visible('error-box')).toBe(false)
  })

  it('says so when one can’t be deleted, and takes one that is already gone as deleted', async () => {
    const twice = () => {
      document.querySelector('#earlier-list .made-delete').click()
      document.querySelector('#earlier-list .made-delete').click()
    }
    await boot({ 'GET /api/songs': reply(LIST), 'DELETE /api/songs/song-1': reply({}, { status: 500 }) })
    twice()
    await flush()
    expect(text('error-box')).toContain('couldn’t be deleted')
    expect(document.querySelectorAll('.earlier-song')).toHaveLength(1)
    await boot({ 'GET /api/songs': reply(LIST), 'DELETE /api/songs/song-1': new Error('offline') })
    twice()
    await flush()
    expect(text('error-box')).toContain('couldn’t be deleted')
    await boot({ 'GET /api/songs': [reply(LIST), reply([])], 'DELETE /api/songs/song-1': reply({}, { status: 404 }) })
    twice()
    await flush()
    expect(visible('error-box')).toBe(false)
    expect(visible('earlier')).toBe(false)
  })

  it('renames one, and leaves it alone without a new name', async () => {
    const ask = vi.spyOn(window, 'prompt')
    const { fetchMock } = await boot({
      'GET /api/songs': [reply(LIST), reply([{ ...LIST[0], title: 'For Dana' }])],
      'PATCH /api/songs/song-1': reply(null, { status: 204 }),
    })
    const button = () => document.querySelector('#earlier-list .made-rename')
    expect(button().getAttribute('aria-label')).toBe('Rename Dana’s <Day>')
    for (const answer of [null, '  ', 'Dana’s <Day>']) {
      ask.mockReturnValue(answer)
      button().click()
      await flush()
    }
    expect(calls(fetchMock, 'PATCH', '/api/songs/song-1')).toHaveLength(0)
    ask.mockReturnValue('For Dana')
    button().click()
    await flush()
    const sent = calls(fetchMock, 'PATCH', '/api/songs/song-1')
    expect(sent).toHaveLength(1)
    expect(sent[0][1].headers['Content-Type']).toBe('application/json')
    expect(JSON.parse(sent[0][1].body)).toEqual({ title: 'For Dana' })
    expect(document.querySelector('.earlier-song span').textContent).toBe('For Dana')
    expect(visible('error-box')).toBe(false)
    expect(visible('panel-home')).toBe(true)
  })

  it('says so when one can’t be renamed', async () => {
    vi.spyOn(window, 'prompt').mockReturnValue('For Dana')
    await boot({ 'GET /api/songs': reply(LIST), 'PATCH /api/songs/song-1': reply({}, { status: 404 }) })
    document.querySelector('#earlier-list .made-rename').click()
    await flush()
    expect(text('error-box')).toContain('couldn’t be renamed')
    await boot({ 'GET /api/songs': reply(LIST), 'PATCH /api/songs/song-1': new Error('offline') })
    document.querySelector('#earlier-list .made-rename').click()
    await flush()
    expect(text('error-box')).toContain('couldn’t be renamed')
  })

  it('offers rename and delete only on the visitor’s own, and says who made the others', async () => {
    await boot({
      'GET /api/songs': reply([
        LIST[0],
        { id: 'song-2', title: 'Ann’s', to: 'Bo', by: 'Ann <A>', mine: false, created: '2026-12-03T10:00:00Z' },
      ]),
    })
    const rows = document.querySelectorAll('#earlier-list .made-row')
    expect(rows).toHaveLength(2)
    expect(rows[0].querySelectorAll('.made-rename, .made-delete')).toHaveLength(2)
    expect(rows[1].querySelectorAll('.made-rename, .made-delete')).toHaveLength(0)
    expect(rows[1].querySelector('.earlier-song').dataset.id).toBe('song-2')
    expect(rows[0].querySelector('.earlier-sub').textContent).toMatch(/^for Dana · \d/)
    expect(rows[1].querySelector('.earlier-sub').textContent).toContain('for Bo · by Ann <A> · ')
  })

  it('says who is asking with a key made once, and the name given', async () => {
    const { fetchMock } = await boot({ 'GET /api/songs': reply(LIST), 'DELETE /api/songs/song-1': reply(null, { status: 204 }) })
    const key = localStorage.getItem('musicmaker.maker')
    expect(key).toMatch(/^[0-9a-f]{32}$/)
    const listed = calls(fetchMock, 'GET', '/api/songs')[0][1].headers
    expect(listed).toEqual({ 'X-Maker-Key': key, 'X-Maker-Name': '' })
    expect($('maker-name').value).toBe('')
    type('maker-name', ' Zoë B ')
    expect(localStorage.getItem('musicmaker.makerName')).toBe(' Zoë B ')
    const button = () => document.querySelector('#earlier-list .made-delete')
    button().click()
    button().click()
    await flush()
    expect(calls(fetchMock, 'DELETE', '/api/songs/song-1')[0][1].headers)
      .toEqual({ 'X-Maker-Key': key, 'X-Maker-Name': 'Zo%C3%AB%20B' })

    // The same key and name the next time the page is opened.
    const again = await boot({ 'GET /api/songs': reply(LIST) })
    expect($('maker-name').value).toBe(' Zoë B ')
    expect(calls(again.fetchMock, 'GET', '/api/songs')[0][1].headers['X-Maker-Key']).toBe(key)
  })

  it('makes do with a key for the visit when the browser keeps nothing', async () => {
    vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => { throw new Error('blocked') })
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => { throw new Error('blocked') })
    const { fetchMock } = await boot({ 'GET /api/songs': reply(LIST), 'GET /api/shows': reply([]) })
    const key = calls(fetchMock, 'GET', '/api/songs')[0][1].headers['X-Maker-Key']
    expect(key).toMatch(/^[0-9a-f]{32}$/)
    expect(calls(fetchMock, 'GET', '/api/shows')[0][1].headers['X-Maker-Key']).toBe(key)
    expect($('maker-name').value).toBe('')
    expect(() => type('maker-name', 'Ann')).not.toThrow()
  })

  it('says so when one cannot be opened, and does without the list when it fails', async () => {
    await boot({ 'GET /api/songs': reply(LIST), 'GET /api/songs/song-1': reply({}, { status: 404 }) })
    document.querySelector('.earlier-song').click()
    await flush()
    expect(text('error-box')).toContain('couldn’t be opened')

    await boot({ 'GET /api/songs': new Error('offline') })
    expect(visible('earlier')).toBe(false)
    await boot({ 'GET /api/songs': reply({}, { status: 500 }) })
    expect(visible('earlier')).toBe(false)
  })

  it('lists a song once it has finished', async () => {
    saveAnswers()
    const { app } = await boot({
      'POST /api/songs': reply({ id: 'song-1' }),
      'GET /api/songs/song-1': reply(DONE),
      'GET /api/songs': [reply([]), reply(LIST)],
    })
    toLastPage(app)
    next()
    await flush()
    expect(document.querySelectorAll('.earlier-song')).toHaveLength(1)
    expect(visible('earlier')).toBe(true)
  })

  it('knows the test choices', () => {
    expect(CHOICES.occasions).toContain('Birthday')
  })

  it('only plays at the plain address from outside, and says nothing of the demo page', async () => {
    await boot()
    expect(document.body.classList.contains('view-only')).toBe(false)
    expect(document.querySelector('.demo-note')).toBeNull()
    await boot({ 'GET /api/choices': reply({ ...CHOICES, demo: { open: false, link: '../demo/music/', left: 5 } }) })
    expect(document.body.classList.contains('view-only')).toBe(true)
    expect(document.querySelector('.demo-note')).toBeNull()
    expect(document.querySelector('a[href="../demo/music/"]')).toBeNull()
    expect(document.getElementById('panel-home').textContent).not.toContain('demo')
    document.body.classList.remove('view-only')
  })

  it('says so on the demo page when the day’s share is used up', async () => {
    await boot({ 'GET /api/choices': reply({ ...CHOICES, demo: { open: true, link: '../demo/music/', left: 3 } }) })
    expect(document.querySelector('.demo-note')).toBeNull()
    await boot({ 'GET /api/choices': reply({ ...CHOICES, demo: { open: true, link: '../demo/music/', left: 0 } }) })
    expect(document.body.classList.contains('view-only')).toBe(false)
    expect(document.querySelector('.demo-note').textContent)
      .toBe('The demo has made all it makes today. Please come back tomorrow.')
  })

  it('does a moment of work before a song from outside, and none at home', async () => {
    const ui = await import('../src/ui.js')
    await boot()
    expect(await (await import('../src/ui.js')).proved({ a: 1 })).toEqual({ a: 1 })
    const { fetchMock } = await boot({
      'GET /api/choices': reply({ ...CHOICES, demo: { open: true, link: '../demo/music/', left: 3 } }),
      'GET /api/proof': [reply({ challenge: 'abc.123.sig', bits: 6 }), reply({}, { status: 500 })],
    })
    const page = await import('../src/ui.js')
    const headers = await page.proved({ a: 1 })
    expect(headers.a).toBe(1)
    expect(headers['X-Proof']).toMatch(/^abc\.123\.sig:\d+$/)
    // The answer's hash starts with six zero bits, and no smaller number's does.
    const bits = async text => {
      const hash = new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(text)))
      return hash[0] === 0 ? 8 + Math.clz32(hash[1]) - 24 : Math.clz32(hash[0]) - 24
    }
    expect(await bits(headers['X-Proof'])).toBeGreaterThanOrEqual(6)
    const n = Number(headers['X-Proof'].split(':')[1])
    for (let i = 0; i < n; i++) expect(await bits(`abc.123.sig:${i}`)).toBeLessThan(6)
    expect(await ui.solve('x', 0)).toBe('x:0')
    expect(calls(fetchMock, 'GET', '/api/proof').length).toBe(1)
    await expect(page.proved({})).rejects.toThrow('isn’t answering')
  })

  it('tells a visitor from outside how long things are kept, and nobody at home', async () => {
    await boot()
    expect(document.querySelectorAll('.keeping').length).toBe(0)
    await boot({ 'GET /api/choices': reply({ ...CHOICES, keeping: { hours: 24, giftDays: 30 } }) })
    const notes = [...document.querySelectorAll('.keeping')]
    expect(notes.map(n => n.parentElement.id)).toEqual(['panel-home', 'panel-song', 'panel-show'])
    expect(notes[0].textContent).toBe('Music Maker is here to try out. What you make is kept for at least ' +
      '24 hours and may be removed after that; a song sent as a gift is kept for 30 days. Until it is ' +
      'deleted, anyone can see and play it.')
  })
})

describe('the lyrics as a picture', () => {
  const open = async id => {
    await boot({
      'GET /api/songs': reply([
        { id: 'song-1', title: 'Dana’s Day', to: 'Dana', created: '2026-12-04T10:00:00Z' },
        { id: 'song-2', title: 'Sam’s Song', to: 'Sam', created: '2026-12-03T10:00:00Z' },
      ]),
      'GET /api/songs/song-1': reply(DONE),
      'GET /api/songs/song-2': reply({ ...DONE, id: 'song-2', title: 'Sam’s Song' }),
    })
    document.querySelectorAll('.earlier-song')[id === 'song-2' ? 1 : 0].click()
    await flush()
  }

  it('is drawn when asked for, in a heart or as a record, with a link to keep it', async () => {
    await open('song-1')
    expect($('lyrics-card').parentElement.id).toBe('panel-song')
    expect($('lyrics-card').nextElementSibling.classList.contains('action-row')).toBe(true)
    expect(visible('lyrics-picture')).toBe(false)
    expect(visible('lyrics-picture-download')).toBe(false)

    $('btn-lyrics-heart').click()
    expect(visible('lyrics-picture')).toBe(true)
    expect($('lyrics-picture').getAttribute('src')).toBe('/api/songs/song-1/lyrics/heart')
    expect(visible('lyrics-picture-download')).toBe(true)
    expect($('lyrics-picture-download').getAttribute('href')).toBe('/api/songs/song-1/lyrics/heart')
    expect($('lyrics-picture-download').hasAttribute('download')).toBe(true)

    $('btn-lyrics-spiral').click()
    expect($('lyrics-picture').getAttribute('src')).toBe('/api/songs/song-1/lyrics/spiral')
    expect($('lyrics-picture-download').getAttribute('href')).toBe('/api/songs/song-1/lyrics/spiral')
  })

  it('is put away when another song is opened, and is then that song’s', async () => {
    await open('song-1')
    $('btn-lyrics-heart').click()
    document.querySelectorAll('.earlier-song')[1].click()
    await flush()
    expect(text('song-title')).toBe('Sam’s Song')
    expect(visible('lyrics-picture')).toBe(false)
    expect(visible('lyrics-picture-download')).toBe(false)
    $('btn-lyrics-spiral').click()
    expect($('lyrics-picture').getAttribute('src')).toBe('/api/songs/song-2/lyrics/spiral')
  })
})

describe('the cover', () => {
  const COVER = 'GET /api/songs/song-1/cover'
  const open = async routes => {
    const booted = await boot({
      'GET /api/songs': reply([{ id: 'song-1', title: 'Dana’s Day', to: 'Dana', created: '2026-12-04T10:00:00Z' }]),
      'GET /api/songs/song-1': reply(DONE),
      ...routes,
    })
    document.querySelector('.earlier-song').click()
    await flush()
    return booted
  }

  it('shows it when it is there, and nothing when the song has none', async () => {
    await open({ [COVER]: reply(null) })
    expect(visible('song-cover')).toBe(true)
    expect($('song-cover').getAttribute('src')).toBe('/api/songs/song-1/cover')
    expect(visible('song-cover-note')).toBe(false)

    const { app, fetchMock } = await open({})
    expect(visible('song-cover')).toBe(false)
    expect(visible('song-cover-note')).toBe(false)
    await vi.advanceTimersByTimeAsync(app.COVER_MS * 3)
    expect(calls(fetchMock, 'GET', '/api/songs/song-1/cover')).toHaveLength(1)
  })

  it('says it is being painted, and keeps asking until it is there', async () => {
    const { app, fetchMock } = await open({
      [COVER]: [reply(null, { status: 202 }), new Error('offline'), reply(null)],
    })
    expect(visible('song-cover-note')).toBe(true)
    expect(visible('song-cover')).toBe(false)
    await vi.advanceTimersByTimeAsync(app.COVER_MS)
    expect(visible('song-cover-note')).toBe(true)
    await vi.advanceTimersByTimeAsync(app.COVER_MS)
    expect(visible('song-cover')).toBe(true)
    expect(visible('song-cover-note')).toBe(false)
    await vi.advanceTimersByTimeAsync(app.COVER_MS * 3)
    expect(calls(fetchMock, 'GET', '/api/songs/song-1/cover')).toHaveLength(3)
  })

  it('stops saying so when the painting fails, or never ends', async () => {
    let booted = await open({ [COVER]: [reply(null, { status: 202 }), reply(null, { status: 404 })] })
    expect(visible('song-cover-note')).toBe(true)
    await vi.advanceTimersByTimeAsync(booted.app.COVER_MS)
    expect(visible('song-cover-note')).toBe(false)
    expect(visible('song-cover')).toBe(false)

    booted = await open({ [COVER]: reply(null, { status: 202 }) })
    await vi.advanceTimersByTimeAsync(booted.app.COVER_MS * 89)
    expect(visible('song-cover-note')).toBe(true)
    await vi.advanceTimersByTimeAsync(booted.app.COVER_MS)
    expect(visible('song-cover-note')).toBe(false)
    expect(calls(booted.fetchMock, 'GET', '/api/songs/song-1/cover')).toHaveLength(90)
  })

  it('stops asking once the song is left', async () => {
    let hold
    const { app, fetchMock } = await open({
      [COVER]: [reply(null, { status: 202 }), () => new Promise(r => { hold = r })],
    })
    await vi.advanceTimersByTimeAsync(app.COVER_MS)
    $('btn-change').click()
    hold(reply(null))
    await flush()
    expect(visible('song-cover')).toBe(false)
    await vi.advanceTimersByTimeAsync(app.COVER_MS * 3)
    expect(calls(fetchMock, 'GET', '/api/songs/song-1/cover')).toHaveLength(2)

    const again = await open({ [COVER]: reply(null, { status: 202 }) })
    $('btn-song-show').click()
    await vi.advanceTimersByTimeAsync(again.app.COVER_MS * 3)
    expect(calls(again.fetchMock, 'GET', '/api/songs/song-1/cover')).toHaveLength(1)
    expect(visible('panel-showform')).toBe(true)
  })
})

describe('the app’s own paths', () => {
  it('start in the folder the page is served in', async () => {
    const { api } = await import('../src/ui.js')
    expect(api('api/songs')).toBe('/api/songs')
    expect(api('api/songs/a b?x=1', 'https://example.com/music/')).toBe('/music/api/songs/a%20b?x=1')
    expect(api('api/songs', 'https://example.com/music/?gift=g1')).toBe('/music/api/songs')
    const { giftLink } = await import('../src/gift.js')
    expect(giftLink('g1')).toBe(`${window.location.origin}/?gift=g1`)
  })
})

describe('reporting a song', () => {
  const LIST = [{ id: 'song-1', title: 'Dana’s Day', to: 'Dana', mine: false, created: '2026-12-04T10:00:00Z' }]
  const REPORT = 'POST /api/songs/song-1/report'
  const RESTORE = 'DELETE /api/songs/song-1/report'
  const open = async (routes = {}, list = LIST) => {
    const page = await boot({ 'GET /api/songs': reply(list), 'GET /api/songs/song-1': reply(DONE), ...routes })
    document.querySelector('.earlier-song').click()
    await flush()
    return page
  }

  it('says on the landing page who may be written about and how something is removed', async () => {
    await boot()
    expect(text('consent')).toContain('Only write about people, and use photos of people, who agreed to it.')
    expect(text('consent')).toContain('are checked')
    expect(text('consent').replace(/\s+/g, ' ')).toContain('“Report or remove this”: it is hidden at once.')
  })

  it('hides it at once, with or without a reason, and says so on the landing page', async () => {
    const ask = vi.spyOn(window, 'prompt').mockReturnValue(null)
    const { fetchMock } = await open({ [REPORT]: reply(null, { status: 204 }) })
    // Anyone may report a song, their own or not.
    expect(visible('btn-song-report')).toBe(true)
    expect(text('btn-song-report')).toBe('Report or remove this song')
    expect(visible('btn-song-restore')).toBe(false)
    expect(visible('song-reported')).toBe(false)
    expect(document.querySelector('.earlier-sub').textContent).not.toContain('reported')
    $('btn-song-report').click()
    await flush()
    // Cancelled: nothing is sent.
    expect(ask).toHaveBeenCalledWith('Why should this song be removed? You can leave this empty.')
    expect(calls(fetchMock, 'POST', '/api/songs/song-1/report')).toHaveLength(0)
    expect(visible('panel-song')).toBe(true)

    ask.mockReturnValue('  that is me ')
    $('btn-song-report').click()
    await flush()
    const sent = calls(fetchMock, 'POST', '/api/songs/song-1/report')
    expect(sent).toHaveLength(1)
    expect(JSON.parse(sent[0][1].body)).toEqual({ reason: 'that is me' })
    expect(sent[0][1].headers['Content-Type']).toBe('application/json')
    expect(sent[0][1].headers['X-Maker-Key']).toMatch(/^[0-9a-f]{32}$/)
    expect(visible('panel-home')).toBe(true)
    expect(visible('error-box')).toBe(true)
    expect(text('error-box')).toBe('Thank you. The song is hidden now, and the owner will look at it.')
    expect($('error-box').classList.contains('note')).toBe(true)
    // The list was read again: at the start, when the song opened, and now.
    expect(calls(fetchMock, 'GET', '/api/songs')).toHaveLength(3)
  })

  it('takes an empty reason, and a song already gone counts as done', async () => {
    vi.spyOn(window, 'prompt').mockReturnValue('')
    const { fetchMock } = await open({ [REPORT]: reply(null, { status: 404 }) })
    $('btn-song-report').click()
    await flush()
    expect(JSON.parse(calls(fetchMock, 'POST', '/api/songs/song-1/report')[0][1].body)).toEqual({ reason: '' })
    expect(text('error-box')).toContain('hidden now')
    expect(visible('panel-home')).toBe(true)
  })

  it('says why a report didn’t go through, as an error', async () => {
    vi.spyOn(window, 'prompt').mockReturnValue('')
    await open({
      [REPORT]: [
        reply({ error: 'That’s a lot of reports from one place.' }, { status: 429 }),
        reply(null, { status: 429 }),
        reply(null, { status: 500 }),
        new TypeError('down'),
        reply(null, { status: 204 }),
      ],
    })
    const expected = [
      '⚠ That’s a lot of reports from one place.',
      '⚠ Please try again later.',
      '⚠ The song couldn’t be reported. Please try again.',
      '⚠ The Music Maker isn’t answering. Please try again in a minute.',
    ]
    for (const message of expected) {
      $('btn-song-report').click()
      await flush()
      expect(text('error-box')).toBe(message)
      expect(visible('error-box')).toBe(true)
      expect($('error-box').classList.contains('note')).toBe(false)
      expect(visible('panel-song')).toBe(true)
    }
    $('btn-song-report').click()
    await flush()
    expect($('error-box').classList.contains('note')).toBe(true)
    // After a note, an error is an error again.
    const { showError } = await import('../src/ui.js')
    showError('No.')
    expect(text('error-box')).toBe('⚠ No.')
    expect($('error-box').classList.contains('note')).toBe(false)
  })

  it('shows the owner a reported song marked, to delete or put back', async () => {
    const { fetchMock } = await open({
      [RESTORE]: [reply(null, { status: 500 }), new TypeError('down'), reply(null, { status: 204 })],
    }, [{ ...LIST[0], mine: true, reported: true }])
    expect(document.querySelector('.earlier-sub').textContent).toMatch(/^for Dana · .* · reported$/)
    expect(visible('btn-song-report')).toBe(false)
    expect(visible('song-reported')).toBe(true)
    expect(text('song-reported')).toBe('Reported: hidden from everyone but you.')
    expect(visible('btn-song-restore')).toBe(true)
    for (let i = 0; i < 2; i++) {
      $('btn-song-restore').click()
      await flush()
      expect(text('error-box')).toBe('⚠ The song couldn’t be put back. Please try again.')
      expect(visible('btn-song-restore')).toBe(true)
    }
    $('btn-song-restore').click()
    await flush()
    const sent = calls(fetchMock, 'DELETE', '/api/songs/song-1/report')
    expect(sent).toHaveLength(3)
    expect(sent[2][1].headers['X-Maker-Key']).toMatch(/^[0-9a-f]{32}$/)
    expect(visible('btn-song-restore')).toBe(false)
    expect(visible('song-reported')).toBe(false)
    expect(visible('btn-song-report')).toBe(true)
    expect(visible('error-box')).toBe(false)
    expect(visible('panel-song')).toBe(true)
  })

  it('counts a report already cleared as put back', async () => {
    await open({ [RESTORE]: reply(null, { status: 404 }) }, [{ ...LIST[0], reported: true }])
    $('btn-song-restore').click()
    await flush()
    expect(visible('btn-song-restore')).toBe(false)
    expect(visible('btn-song-report')).toBe(true)
  })

  it('shows a song that isn’t listed, one just made, as not reported', async () => {
    await open({}, [{ ...LIST[0], id: 'song-2', reported: true }, LIST[0]])
    expect(visible('btn-song-report')).toBe(true)
    expect(visible('btn-song-restore')).toBe(false)
    const { app } = await boot({ 'GET /api/songs/song-9': reply({ ...DONE, id: 'song-9' }) })
    localStorage.setItem(app.PENDING_KEY, JSON.stringify('song-9'))
    await boot({ 'GET /api/songs/song-9': reply({ ...DONE, id: 'song-9' }) })
    expect(visible('panel-song')).toBe(true)
    expect(visible('btn-song-report')).toBe(true)
    expect(visible('song-reported')).toBe(false)
  })

  it('says why a new name can’t be used, in the server’s words', async () => {
    vi.spyOn(window, 'prompt').mockReturnValue('For Dana')
    await boot({
      'GET /api/songs': reply([{ ...LIST[0], mine: true }]),
      'PATCH /api/songs/song-1': [
        reply({ error: 'Those words can’t be used here. Please change them and try again.' }, { status: 400 }),
        reply(new Error('no body'), { status: 500 }),
      ],
    })
    document.querySelector('#earlier-list .made-rename').click()
    await flush()
    expect(text('error-box')).toBe('⚠ Those words can’t be used here. Please change them and try again.')
    document.querySelector('#earlier-list .made-rename').click()
    await flush()
    expect(text('error-box')).toBe('⚠ That couldn’t be renamed. Please try again.')
  })
})

describe('an instrumental', () => {
  const TUNE = { id: 'tune-1', stage: 'DONE', title: 'Morning on the Lake', lyrics: '' }
  const KEPT = { kind: 'instrumental', title: 'Morning on the Lake', feeling: 'Joyful', style: 'pop', tempo: 'slow', length: 'full' }
  const MADE = {
    'POST /api/songs': reply({ id: 'tune-1' }),
    'GET /api/songs/tune-1': [reply({ id: 'tune-1', stage: 'MUSIC', title: 'Morning on the Lake', lyrics: '' }), reply(TUNE)],
    'GET /api/songs/tune-1/answers': reply(KEPT),
  }
  /** Answers the six questions up to the last page. */
  const answer = () => {
    $('btn-home-tune').click()
    type('input', 'Morning on the Lake')
    next()
    pick('Joyful')
    next()
    next()
    pick('Pop')
    next()
    next()
  }

  it('asks its own short set of questions, none about people', async () => {
    const { app } = await boot()
    $('btn-home-tune').click()
    expect(visible('panel-wizard')).toBe(true)
    expect(app.TUNE_STEPS.map(s => s.id)).toEqual(['title', 'feeling', 'cover', 'style', 'tempo', 'length'])
    expect(text('question')).toBe('What is the piece called?')
    expect(text('step-count')).toBe('Question 1 of 6')
    expect($('input').maxLength).toBe(80)
    expect($('btn-next').disabled).toBe(true)
    type('input', 'Morning on the Lake')
    next()
    expect(text('question')).toBe('What feeling should the music convey?')
    expect([...document.querySelectorAll('#answer .choice')].map(b => b.textContent)).toEqual(CHOICES.feelings)
    expect($('btn-next').disabled).toBe(true)
    type('input', 'like the first snow')
    expect($('btn-next').disabled).toBe(false)
    next()
    expect(text('question')).toBe('How should the cover look?')
    next()
    expect(text('question')).toBe('What style of music?')
    pick('Pop')
    next()
    expect(text('question')).toBe('How fast?')
    next()
    expect(text('question')).toBe('How long?')
    expect(text('btn-next')).toBe('🎹 Make my music')
    $('btn-back').click()
    expect(text('btn-next')).toBe('Next')
  })

  it('is made without lyrics: played, not written or sung', async () => {
    const { app, fetchMock } = await boot(MADE)
    answer()
    next()
    expect(text('working-title')).toBe('Playing your music…')
    await flush()
    expect(text('working-title')).toBe('Playing your music…')
    expect(text('working-song-title')).toBe('Morning on the Lake')
    expect(visible('working-lyrics-card')).toBe(false)
    const sent = JSON.parse(calls(fetchMock, 'POST', '/api/songs')[0][1].body)
    expect(sent).toMatchObject({ kind: 'instrumental', title: 'Morning on the Lake', feeling: 'Joyful', style: 'pop' })
    await vi.advanceTimersByTimeAsync(app.POLL_MS)
    expect(visible('panel-song')).toBe(true)
    expect(text('song-title')).toBe('Morning on the Lake')
    // Nothing that needs words: no lyrics, no picture of them, no singing them again.
    expect(visible('song-lyrics')).toBe(false)
    expect(visible('lyrics-card')).toBe(false)
    expect(visible('btn-retake')).toBe(true)
    expect(visible('btn-change')).toBe(true)
    expect(visible('btn-resing')).toBe(false)
    expect(text('btn-new')).toBe('Start a new piece')
  })

  it('goes back to its own questions for another take, a change, or a new piece', async () => {
    await boot({
      'GET /api/songs': reply([{ id: 'tune-1', title: 'Morning on the Lake', to: '', instrumental: true, mine: true, created: '2026-12-28T10:00:00Z' }]),
      'GET /api/songs/tune-1': reply(TUNE),
      'GET /api/songs/tune-1/answers': reply(KEPT),
    })
    expect(document.querySelector('.earlier-sub').textContent).toMatch(/^instrumental · /)
    document.querySelector('.earlier-song span').click()
    await flush()
    $('btn-retake').click()
    expect(text('question')).toBe('What style of music?')
    expect(text('step-count')).toBe('Question 4 of 6')
    $('btn-song-home').click()
    document.querySelector('.earlier-song span').click()
    await flush()
    $('btn-change').click()
    expect(text('question')).toBe('What is the piece called?')
    expect($('input').value).toBe('Morning on the Lake')
    $('btn-song-home').click()
    document.querySelector('.earlier-song span').click()
    await flush()
    $('btn-new').click()
    expect(text('question')).toBe('What is the piece called?')
    expect($('input').value).toBe('')
    expect(JSON.parse(localStorage.getItem('musicmaker.answers')).kind).toBe('instrumental')
    // A song from the landing page is a song with words again.
    $('btn-back').click()
    $('btn-home-song').click()
    expect(text('question')).toBe('Who is the song for?')
    expect(JSON.parse(localStorage.getItem('musicmaker.answers')).kind).toBeUndefined()
  })

  it('gives the page back to a song with words opened after it', async () => {
    await boot({
      'GET /api/songs': reply([
        { id: 'tune-1', title: 'Morning on the Lake', to: '', instrumental: true, mine: true, created: '2026-12-28T10:00:00Z' },
        { id: 'song-1', title: 'Dana’s Day', to: 'Dana', mine: true, created: '2026-12-04T10:00:00Z' },
      ]),
      'GET /api/songs/tune-1': reply(TUNE),
      'GET /api/songs/tune-1/answers': reply(KEPT),
      'GET /api/songs/song-1': reply(DONE),
      'GET /api/songs/song-1/answers': reply(ANSWERS),
    })
    const rows = () => [...document.querySelectorAll('.earlier-song span:first-child')]
    rows()[0].click()
    await flush()
    expect(visible('lyrics-card')).toBe(false)
    rows()[1].click()
    await flush()
    expect(visible('song-lyrics')).toBe(true)
    expect(visible('lyrics-card')).toBe(true)
    expect(visible('btn-resing')).toBe(true)
    expect(text('btn-new')).toBe('Start a new song')
  })

  it('says a song being sung is sung, whatever was last asked for in this browser', async () => {
    saveAnswers(KEPT)
    localStorage.setItem('musicmaker.pendingSong', '"song-1"')
    const booting = boot({
      'GET /api/songs/song-1': [reply({ id: 'song-1', stage: 'MUSIC', title: 'Dana’s Day', lyrics: 'la' }), reply(DONE)],
    })
    await vi.advanceTimersByTimeAsync(100)
    expect(text('working-title')).toBe('Singing your song…')
    await vi.advanceTimersByTimeAsync(3000)
    await booting
    expect(visible('panel-song')).toBe(true)
  })

  it('has its slideshow painted from the feeling of the music', async () => {
    await boot({
      'GET /api/songs': reply([{ id: 'tune-1', title: 'Morning on the Lake', to: '', instrumental: true, created: '2026-12-28T10:00:00Z' }]),
      'GET /api/songs/tune-1': reply(TUNE),
      'GET /api/songs/tune-1/answers': reply(null, { status: 403 }),
    })
    document.querySelector('.earlier-song span').click()
    await flush()
    $('btn-song-show').click()
    $('show-form').dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))
    $('show-mode-paint').click()
    expect(text('show-note')).toContain('from the feeling of the music, and from what you ask for')
  })
})

describe('a song from your own lyrics', () => {
  const WORDS = '[Verse 1]\nThe road is long'
  const SONG = { id: 'own-1', stage: 'DONE', title: 'The Long Way Home', lyrics: WORDS }
  const KEPT = { kind: 'lyrics', title: 'The Long Way Home', words: WORDS, feeling: 'Joyful', style: 'pop', voice: 'male', tempo: 'slow' }
  const LISTED = { id: 'own-1', title: 'The Long Way Home', to: '', own: true, mine: true, created: '2026-12-29T10:00:00Z' }
  const MADE = {
    'POST /api/songs': reply({ id: 'own-1' }),
    'GET /api/songs/own-1': [reply({ id: 'own-1', stage: 'MUSIC', title: 'The Long Way Home', lyrics: WORDS }), reply(SONG)],
    'GET /api/songs/own-1/answers': reply(KEPT),
  }

  it('asks for the words, then what kind of song they are, and nothing about people', async () => {
    const { app } = await boot()
    $('btn-home-own').click()
    expect(visible('panel-wizard')).toBe(true)
    expect(app.OWN_STEPS.map(s => s.id)).toEqual(['title', 'words', 'style', 'feeling', 'voice', 'tempo', 'cover'])
    expect(text('question')).toBe('What is your song called?')
    expect(text('step-count')).toBe('Question 1 of 7')
    expect($('input').maxLength).toBe(80)
    expect($('btn-next').disabled).toBe(true)
    type('input', 'The Long Way Home')
    next()
    expect(text('question')).toBe('What are the lyrics?')
    expect($('input').tagName).toBe('TEXTAREA')
    expect($('input').classList.contains('lyrics-edit')).toBe(true)
    expect($('input').maxLength).toBe(5000)
    expect($('input').placeholder).toContain('[Chorus]')
    expect($('btn-next').disabled).toBe(true)
    type('input', 'The road is long')
    expect($('btn-next').disabled).toBe(false)
    next()
    expect(text('question')).toBe('What style of music?')
    pick('Pop')
    next()
    expect(text('question')).toBe('How should the song feel?')
    expect([...document.querySelectorAll('#answer .choice')].map(b => b.textContent)).toEqual(CHOICES.feelings)
    pick('Joyful')
    next()
    expect(text('question')).toBe('Who should sing it?')
    // The words typed are kept when a page is gone back to.
    $('btn-back').click()
    $('btn-back').click()
    $('btn-back').click()
    expect($('input').value).toBe('The road is long')
  })

  it('is sung at once, with the words on the page and none written', async () => {
    saveAnswers(KEPT)
    const { app, fetchMock } = await boot(MADE)
    $('btn-home-own').click()
    for (let i = 0; i < 6; i++) next()
    expect(text('question')).toBe('What should the cover show?')
    expect(text('btn-next')).toBe('🎵 Make my song')
    next()
    expect(text('working-title')).toBe('Singing your song…')
    expect(text('working-song-title')).toBe('The Long Way Home')
    expect(text('working-lyrics')).toBe(WORDS)
    expect(visible('working-lyrics-card')).toBe(true)
    await flush()
    const sent = JSON.parse(calls(fetchMock, 'POST', '/api/songs')[0][1].body)
    expect(sent).toMatchObject({ kind: 'lyrics', title: 'The Long Way Home', words: WORDS, feeling: 'Joyful', style: 'pop' })
    await vi.advanceTimersByTimeAsync(app.POLL_MS)
    expect(visible('panel-song')).toBe(true)
    expect(text('song-lyrics')).toBe(WORDS)
    // It is a song like any other: its lyrics drawn, sung again, taken again.
    expect(visible('lyrics-card')).toBe(true)
    expect(visible('btn-resing')).toBe(true)
    expect(text('btn-new')).toBe('Start a new song')
  })

  it('is listed as one, and goes back to its own questions', async () => {
    await boot({
      'GET /api/songs': reply([LISTED]),
      'GET /api/songs/own-1': reply(SONG),
      'GET /api/songs/own-1/answers': reply(KEPT),
    })
    expect(document.querySelector('.earlier-sub').textContent).toMatch(/^own lyrics · /)
    document.querySelector('.earlier-song span').click()
    await flush()
    $('btn-retake').click()
    expect(text('question')).toBe('What style of music?')
    expect(text('step-count')).toBe('Question 3 of 7')
    $('btn-song-home').click()
    document.querySelector('.earlier-song span').click()
    await flush()
    $('btn-change').click()
    expect(text('question')).toBe('What is your song called?')
    next()
    expect($('input').value).toBe(WORDS)
    $('btn-song-home').click()
    document.querySelector('.earlier-song span').click()
    await flush()
    $('btn-new').click()
    expect(text('question')).toBe('What is your song called?')
    expect($('input').value).toBe('')
    expect(JSON.parse(localStorage.getItem('musicmaker.answers')).kind).toBe('lyrics')
  })

  it('starts a written song anew from a written song, whoever made it', async () => {
    await boot({
      'GET /api/songs': reply([{ id: 'song-1', title: 'Dana’s Day', to: 'Dana', created: '2026-12-04T10:00:00Z' }]),
      'GET /api/songs/song-1': reply(DONE),
      'GET /api/songs/song-1/answers': reply(null, { status: 403 }),
    })
    document.querySelector('.earlier-song span').click()
    await flush()
    $('btn-new').click()
    expect(text('question')).toBe('Who is the song for?')
  })
})
