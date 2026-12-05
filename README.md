# Music Maker

A page that asks a few questions about someone (who the song is for and from, the occasion, how
you met, what you think of when you think of them, a music style) and makes them a song. One
question per page, then one press: the lyrics are written, the song is sung, and the page plays it.

```
browser ── POST /api/songs {answers} ──► music-maker :8085
   1. lyrics: router /v1/messages, model "brainiac" (stays on the LAN)   ~20 s
   2. music:  router /v1/audio/music (ACE-Step 1.5 on the 64 GB Studio)  ~1 min for a short song
   3. kept:   ~/ai-env/music-maker/songs/<id>.mp3 + <id>.json
browser ── GET /api/songs/<id> every 3 s ──► stage LYRICS → MUSIC → DONE (or ERROR)
```

The music step goes through the router, as text to speech does: ACE-Step runs on the 64 GB Studio
(`cluster-build/ops/music`), and the router unloads that Studio's coder model while songs are made
and loads it again afterwards (Ai-router's CLAUDE.md, "Song generation").

## The pieces

| File | What it does |
|---|---|
| `Catalog` | The choices the wizard offers (occasions, relationships, styles, tones, tempos, lengths, voices), served at `/api/choices`. A style carries the tags the music model is given; a tone carries words for the lyric writer and tags for the music model. Add or reword choices here only. |
| `SongRequest` | The wizard's answers, trimmed and capped. Only the two names are required. |
| `LyricsWriter` | The lyric prompt (`SYSTEM` rules + the answers + the sections for the chosen length) and the reading of the model's answer: title line, section headings normalized to `[Verse 1]`, markdown and typographic marks removed, at most four lines a section (two in the outro). Asks twice before giving up. |
| `SongSound` | What the music model gets: the style tags (style + voice + tone + tempo), the lyrics with names respelled the way they sound, and the song's length in seconds, worked out from the lyrics (about two words a second). |
| `MusicClient` | The router's `POST /v1/audio/music`: style, lyrics, length and tempo in, MP3 out. |
| `SongJobs` | Runs a song in the background; the job id is the song id. Jobs are forgotten an hour after they finish; the newest 10 songs stay on disk. |
| `SongStore` | `<id>.mp3` and `<id>.json` in `music-maker.songs-dir`. Keeps the newest `music-maker.max-songs` (10); saving a song deletes the oldest past that. |
| `SongController` | `/api/choices`, `POST /api/songs`, `GET /api/songs`, `GET /api/songs/{id}`, `GET /api/songs/{id}/audio`. |
| `frontend/` | The wizard (vanilla JS, Vite, Vitest). `STEPS` in `src/app.js` is the list of pages; answers and a song in progress are kept in `localStorage`, so a reload carries on. Spock's palette and typefaces. |

## Tuning how good the songs are

- **Lyrics**: `LyricsWriter.SYSTEM` (the rules) and `Catalog.TONES` (what each tone asks for).
  The lyric model is `music-maker.lyrics-model` (`brainiac`).
- **Sound**: each style's `tags` in `Catalog.STYLES`; `SongSound.style` adds voice, tone and tempo.
- **Model**: which ACE-Step models the server loads is `cluster-build/ops/music/install.sh`
  (the 2B turbo model and the 1.7B planner; the XL model and 4B planner were tried on the Studio on
  2026-12-04 and need about 70 GB, more than it has).
- **Names sung wrong**: the "sounds like" page; `SongSound.sung` swaps the spelling in the lyrics
  the model sings, never in the lyrics shown.

## Build, run, deploy

```bash
./gradlew check                  # Spotless, PMD, tests + 95% coverage (Java and the page)
./gradlew bootJar && ./run.sh    # http://localhost:8085
cd frontend && npm run dev       # the page with hot reload on :5175, API proxied to :8085
./deploy.sh                      # to ~/ai-env/music-maker (launchd: deploy/com.lantz.music-maker.plist)
```

Settings are `music-maker.*` in `application.properties`; hosts come from
`~/ai-env/cluster/cluster.properties` (`cluster.router.url`, `cluster.music.url`).
