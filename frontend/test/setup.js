// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Brian Lantz

import { afterEach } from 'vitest'

// In-memory localStorage. Needed because Node 25's own (file-backed) localStorage global shadows
// jsdom's and is unusable without --localstorage-file (same as spock's test setup).
class MemoryStorage {
  #items = new Map()
  getItem(k) {
    return this.#items.has(k) ? this.#items.get(k) : null
  }
  setItem(k, v) {
    this.#items.set(k, String(v))
  }
  removeItem(k) {
    this.#items.delete(k)
  }
  clear() {
    this.#items.clear()
  }
}

const storage = new MemoryStorage()
Object.defineProperty(globalThis, 'localStorage', { value: storage, configurable: true })
Object.defineProperty(window, 'localStorage', { value: storage, configurable: true })

afterEach(() => storage.clear())
