// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Brian Lantz

import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { vi } from 'vitest'

const html = readFileSync(resolve(__dirname, '../index.html'), 'utf8')
const markup = html.slice(html.indexOf('<body>') + 6, html.indexOf('<script'))

export const CHOICES = {
  occasions: ['Birthday', 'Wedding'],
  relationships: ['sister', 'friend'],
  styles: [{ id: 'country', label: 'Country' }, { id: 'pop', label: 'Pop' }],
  tones: [{ id: 'funny', label: 'Funny' }],
  teasings: [{ id: 'none', label: 'None, keep it sweet' }, { id: 'roast', label: 'No mercy' }],
  tempos: [{ id: 'style', label: 'Whatever suits the style' }, { id: 'slow', label: 'Slow' }],
  lengths: [{ id: 'short', label: 'Short' }, { id: 'full', label: 'Full song' }],
  voices: [{ id: 'female', label: 'A woman’s voice' }, { id: 'male', label: 'A man’s voice' }],
  feelings: ['Calm and peaceful', 'Joyful'],
}

/** A fetch Response stand-in. */
export function reply(body, { status = 200 } = {}) {
  return {
    ok: status >= 200 && status < 300,
    status,
    json: () => (body instanceof Error ? Promise.reject(body) : Promise.resolve(body)),
  }
}

/**
 * Fresh page + fresh module state. `routes` maps "METHOD path" to a reply, an Error (the fetch
 * fails), an array of those used in turn (the last one repeats), or a function (url, init) => reply.
 * /api/choices, an empty /api/songs and an empty /api/shows are answered unless a route says otherwise.
 */
export async function boot(routes = {}) {
  document.body.innerHTML = markup
  const all = { 'GET /api/choices': reply(CHOICES), 'GET /api/songs': reply([]), 'GET /api/shows': reply([]), ...routes }
  const turns = {}
  const fetchMock = vi.fn(async (url, init = {}) => {
    const key = `${init.method || 'GET'} ${url}`
    // A song has no cover unless a route says so.
    if (!(key in all) && /^GET .*\/cover$/.test(key)) return reply(null, { status: 404 })
    if (!(key in all)) throw new Error(`unexpected fetch ${key}`)
    let r = all[key]
    if (Array.isArray(r)) {
      turns[key] = turns[key] ?? 0
      r = r[Math.min(turns[key]++, r.length - 1)]
    }
    if (r instanceof Error) throw r
    return typeof r === 'function' ? r(url, init) : r
  })
  vi.stubGlobal('fetch', fetchMock)
  window.scrollTo = vi.fn()
  // jsdom plays no media and draws no frames.
  window.HTMLMediaElement.prototype.pause = vi.fn()
  vi.stubGlobal('requestAnimationFrame', vi.fn(() => 7))
  vi.stubGlobal('cancelAnimationFrame', vi.fn())
  vi.resetModules()
  const app = await import('../src/app.js')
  await app.start()
  return { app, fetchMock }
}

export const $ = id => document.getElementById(id)
export const visible = id => !$(id).classList.contains('hidden')
export const text = id => $(id).textContent

export function type(target, value) {
  const node = typeof target === 'string' ? $(target) : target
  node.value = value
  node.dispatchEvent(new Event('input', { bubbles: true }))
}

export const next = () =>
  $('step-form').dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))

export function pick(label) {
  const button = [...document.querySelectorAll('.choice')].find(b => b.textContent === label)
  button.click()
}

/** Lets pending promise callbacks run. */
export const flush = async () => {
  for (let i = 0; i < 20; i++) await Promise.resolve()
}

/** Puts files in a file input, as choosing them would. */
export function choose(id, ...names) {
  const files = names.map(n => new File(['x'], n))
  Object.defineProperty($(id), 'files', { value: files, configurable: true })
  $(id).dispatchEvent(new Event('change', { bubbles: true }))
  return files
}

/** The calls made to a "METHOD path". */
export const calls = (fetchMock, method, url) =>
  fetchMock.mock.calls.filter(c => c[0] === url && (c[1]?.method || 'GET') === method)
