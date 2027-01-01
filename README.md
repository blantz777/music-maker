# Music Maker

![Music Maker: answers become lyrics, a song, and a gift page](docs/banner.svg)

![Music Maker: the landing page, with Create a song and Create a slideshow](docs/screenshot.jpg)

A page that asks a few questions about someone (who the song is for and from, the occasion, how
you met, what you think of when you think of them, a music style) and makes them a song. One
question per page, then one press: the lyrics are written, the song is sung, and the page plays it.

The page opens on a landing page: "Create a song" starts the questions, "Sing my own lyrics"
and "Create an instrumental" each a shorter set, "Create a slideshow" starts the slideshow's, and below them everyone's songs and
slideshows are listed, with who made each.

**Try it: [www.blantz.net/demo/music](https://www.blantz.net/demo/music/)** (how it is served there
is under "Under a path of another site" and "Open for demonstrations").

```
browser ── POST /api/songs {answers} ──► music-maker :8085
   1. lyrics: the brainiac model through the router's Ollama gateway     ~20 s
              (/ollama/ultra128/api/chat; stays on the LAN)
   2. music:  router /v1/audio/music (ACE-Step 1.5 on the 64 GB Studio)  ~1 min for a short song
   3. kept:   ~/ai-env/music-maker/songs/<id>.mp3 + <id>.json
browser ── GET /api/songs/<id> every 3 s ──► stage LYRICS → MUSIC → DONE (or ERROR)
```

The music step goes through the router, as text to speech does: ACE-Step runs on the 64 GB Studio
(`cluster-build/ops/music`), and the router unloads that Studio's coder model while songs are made
and loads it again afterwards (`Ai-router/documentation/reference/media.md`, "Song generation").

## A song from your own lyrics

The maker brings the words (music-maker#7): seven questions, none about people. The title, the
lyrics (typed or pasted into one tall box), then what kind of song they are: style, how it should
feel (one from the instrumental's list, or typed), who sings, how fast, and the cover. The answers
carry `kind: "lyrics"` and the lyrics themselves as `words` (`SongRequest.own`).

- Nothing is written: `SongJobs` sings `words` as they are. They are kept the way a take's changed
  lyrics are (`LyricsWriter.typed`): headings such as `[Chorus]` stay, a first section is named
  when there is none, at most 80 lines; more than 5000 characters are refused with a sentence.
- The tags are a written song's, with the feeling in the tone's place (`SongSound.style`). The
  length follows from the lyrics, so there is no length page.
- A visitor's lyrics are read with the other answers before the song is started, and again in the
  job before they are sung.
- The kept song is a song like any other (cover, lyrics picture, slideshow, gift, "Same lyrics,
  new music"). A take of it is kept with the title and lyrics it was sung with
  (`SongRequest.worded`), so "Change my answers" opens on those. It is for nobody by name: lists
  say "own lyrics" (`own` in `GET /api/songs`), and a gift page shows its title.

## An instrumental

Music without words (music-maker#6): six questions, none about people. Its title, the feeling it
should convey (one from a list, or typed), how the cover should look, then the style, tempo and
length pages a song has. The answers carry `kind: "instrumental"` (`SongRequest`), and each kind
keeps only its own answers.

- No lyrics are written. The music model is given `[Instrumental]` in place of lyrics, which is
  how ACE-Step is told nobody sings, so the router's `/v1/audio/music` is unchanged. The tags are
  the style's without its singer, the feeling, the tempo and "instrumental, no vocals"
  (`SongSound.style`).
- Its length is the length page's answer alone (`Catalog.Length.seconds`: 60, 120 or 180); a
  song's follows from its lyrics.
- The job starts at `MUSIC`, and the kept song has empty lyrics: that is how the page knows to
  leave out the lyrics, the lyrics picture (404 for one) and "Same lyrics, new music". "Another
  take" and "Change my answers" open the instrumental's own questions.
- The cover is painted from the cover answer with the feeling as its mood.
- A painted slideshow has no lyrics to follow, so its pictures are planned from the feeling, the
  style and the cover answer, with what the maker asks for (`ShowJobs.words`).
- A gift page shows the title where a song's shows who it is for.

## Making a song again

A song is kept with every answer it was made from (`<id>.json`, the `Song`), for as long as the
song is. Its maker, and nobody else, gets them back (`GET /api/songs/{id}/answers`; 403 for
anyone else: the answers say things about two people, and everyone can open every song), and
with them three buttons under the song:

- **Another take** opens the questions at the style, with everything before it as it was. New
  lyrics are written from the same story, and they can be sung in another style, voice, tempo or
  length.
- **Same lyrics, new music** shows the title and the lyrics to change, for when a word or a line
  is slightly off, and the style, voice and tempo. Nothing is written: the lyrics are sung as they
  stand on the page (`POST /api/songs/{id}/takes`, `LyricsWriter.typed` tidies what was typed:
  section names as `[Verse 1]`, at most 80 sung lines). Left as it is, it is another performance
  of the same song.
- **Change my answers** opens the first question with every answer filled in.

Each makes a new song beside the first, which stays; a take counts against a visitor's share as
a new song does, and a visitor's changed lyrics are read as their answers are. A song made
before an answer was asked for has that answer's default.

## Who may change what

Everyone who can open the page sees and plays every song and slideshow, but only its maker renames
or deletes one (`Makers`). There is no sign-in:

- A browser makes itself a random key, keeps it (`localStorage`), and sends it with each request
  (`X-Maker-Key`). What it creates is stamped with the key's SHA-256 and with the name typed into
  "Your name" on the landing page (`X-Maker-Name`, listed as "by …"), in
  `music-maker.makers-dir` (`~/ai-env/music-maker/makers/<id>.json`).
- The lists say which entries are the visitor's (`mine`); only those show ✎ (rename, `PATCH
  /api/songs/{id}` or `/api/shows/{id}` with `{"title"}`) and ✕ (delete, `DELETE` on the same
  paths; one press asks "Delete?", a second deletes it with its audio, cover, pictures and video).
  The server answers 403 to anyone else.
- A request from defiant itself (not through the reverse proxy, and not from another machine on
  the home network) is the owner's and may change anything, including what was made before there
  were makers. To manage the lists, open `http://10.0.1.252:8085/` in a browser on defiant: since
  2026-12-17 the app runs on `mini1`, and defiant counts as the owner through `cluster.web.trusted`
  (cluster-build#69). Every other machine at
  home is an ordinary visitor (cluster-build#44).
- A key lives in one browser: another device, a private window, or a browser whose data was
  cleared is another maker.
- Each maker keeps their newest `music-maker.max-per-maker` (10) songs and as many slideshows;
  making one more drops their own oldest. `music-maker.max-songs` and `music-maker.max-shows` (100)
  are the limits for everyone together.

A gift page of a deleted song stops working.

## A fair share for visitors

Anyone can open the page from outside, and a song is minutes of work on machines the whole
cluster shares, so a visitor gets a fair share and no more (`FairShare`, `WriteGuard`). A request
straight from the home network (no `X-Forwarded-For`) is held only to the two limits that protect
the machines, marked below.

| Limit | Setting (`music-maker.`) | Default |
|---|---|---|
| Nothing is made or changed from outside without a browser key (the page always sends one) | | |
| Songs and slideshows together that one outside address starts in an hour, whatever keys it sends | `max-per-address-per-hour` | 6 |
| Requests that make or change anything (a name sung, a gift page, an MP4, a rename, a delete, and the above) from one outside address in an hour | `max-writes-per-address-per-hour` | 60 |
| Songs, and slideshows, in the making at once (home network too) | `max-waiting` | 6 |
| Of those, one maker's | `max-waiting-per-maker` | 2 |
| Songs kept, and slideshows kept, by everyone together (home network too) | `max-songs`, `max-shows` | 100 |
| MP4s asked for at once; one is encoded at a time | `max-videos-waiting` | 3 |
| Gift pages kept; a gift whose song is gone is dropped, then the oldest | `max-gifts` | 500 |
| Uploaded audio and photos waiting on disk for their slideshows | `max-upload-bytes-waiting` | 2 GB |

- A key is the browser's own word: a new key for every song would slip past each limit per
  maker. The address is the one the reverse proxy saw (the last in `X-Forwarded-For`), which is
  not the sender's to choose. The counts are in memory, so a restart forgets them.
- Nothing made at home, and nothing from outside under a day old, is dropped to make room for
  someone else's ("Open for demonstrations" has what does give way). Once as many as are kept are
  kept and nothing can give way, a visitor whose own oldest can't make the room is told Music
  Maker is full.
- The key, the address's share, the room for uploads and how many slideshows are in the making
  are checked by a filter, before the request's body is read: an upload that is refused is not
  written to disk first. A refusal is `{"error"}` with status 400 (no key) or 429.
- A failed song says only that the lyrics or the music couldn't be made; what went wrong inside
  is in the log.
- An uploaded recording or photo that is text is refused: to ffmpeg a text file can be a
  playlist, a list of other files and addresses to read in its place. ffmpeg may open local
  files only for the file it reads first (`-protocol_whitelist file,pipe`). A file that begins
  like such a list (`ffconcat`, `#EXTM3U`, or anything in angle brackets) is refused as well,
  however it is dressed up as not being text.
- A recording (an upload or one from a link) longer than `music-maker.max-recording-seconds`
  (1200: 20 minutes) is refused with a sentence saying so; no more than that is converted.
- A request that is not an upload carries at most 64 KB (`music-maker.max-body-bytes`), and so
  do the text fields of an upload together; more is a 413.
- The log holds ids, counts and lengths, not titles, descriptions or what a recording says.
  (The one exception is the safety check's own sentence about what it refused.)
- Uploads left by an earlier run (`shows/tmp`) are removed at a start.

## Covers and slideshows

The wizard's last question asks what the song's cover should show (it can be left empty). The
cover is painted after the song is playable, about five minutes later: the song page shows it when
it is ready, and it is set into the MP3 as its artwork (`<id>.jpg` beside the song).

A slideshow plays pictures along with a recording, each fading into the next with a slow zoom. Its
form asks one question per page, as the song's does: its name, its song (skipped when it was
opened from a Music Maker song), its pictures. The recording is a kept song, "My own song" (any
audio file you upload) or "A song from a link": the server downloads a link itself (`audioUrl`,
app-commons' `GuardedFetcher`), and because the page is open to anyone it only follows `http(s)` links to public
addresses, never to this machine or the home network, checks every redirect the same way, and
stops at 100 MB. A link has to point at the audio file itself, not at a page that plays it. A
slideshow without a title takes its song's, or its recording's file name ("Road_trip.m4a" is
listed as "Road trip"). The pictures are your own photos (JPEG, PNG,
HEIC; up to `music-maker.max-photos`) or painted from the words (one for
about every 20 seconds, 4 to `music-maker.max-slides`; under a minute each). An uploaded
recording's words are heard by the cluster's Whisper server (`music-maker.whisper-url`,
`Transcriber`) and the pictures follow them, as they follow a kept song's lyrics; a description is
optional and says what the pictures should bring out (a setting, a look, a subject), for a kept
song too. Where it says how people look ("she is 52 with short blond hair"), those looks are listed
once and added to every picture that shows them, so the people stay alike. When the description
or the words say that years pass ("now, 27 years later"), the people are listed for the earlier
time and for now, each picture belongs to one of the two, and its people look their age then; each slideshow's folder
keeps `scenes.txt`, what every picture was painted from, and `answers.json` (`ShowAnswers`): what
its maker asked for (title, song or where the recording came from, description, how many photos),
the words heard in an uploaded recording, and the scenes, kept for as long as the slideshow is, as
a song's answers are. Nothing serves either file. Its maker has "Make this slideshow again"
under it: the questions open with the title, the kind of pictures and the description filled in
(`GET /api/shows/{id}/answers`, the maker's alone), the recording is not asked for again
(`POST /api/shows` with `showId`: the first one's song while that is kept, else a copy of its own
`audio.mp3`), and the result is a new slideshow beside the first. A recording
with fewer than eight words is painted from the description alone, or from its title. Painted slideshows are painted one at a
time, in the order they were asked for (`WaitingLine`): the art server paints one picture at a
time, so two at once would take turns picture by picture and both finish late. One that waits
shows how many are ahead of it and about how long until it starts, from the pictures those still
need and how long the last picture took. Photo slideshows don't wait. The page plays it,
and "Make a video" writes it as an MP4 (1280x720, a few seconds of ffmpeg). "Share a link"
gives a link that opens the page straight on that slideshow (`/?show=<id>`; it starts with
`music-maker.public-url` when that is set, as a gift's does), for any slideshow, a song's or not. Each is a folder in
`music-maker.shows-dir`; how many are kept is under "Who may change what".

Pictures come from the router's `POST /v1/images/art` (Z-Image Turbo for slides, Qwen-Image for
covers, on the 64 GB Studio: `cluster-build/ops/art`). ffmpeg and ffprobe (`music-maker.ffmpeg`,
`music-maker.ffprobe`, Homebrew's by default) do the converting. Without the art server, songs and
photo slideshows work as before; covers and painted slideshows don't appear.

## Under a path of another site

The page's own requests (`api()` in `ui.js`) and its built files are relative to the folder the
page is served in, and a gift link is that folder plus `?gift=<id>`. So a reverse proxy can serve
Music Maker under a path (`/music/` passed on to `http://defiant:8085/`) with nothing set here.
That is how it is public: Apache on `www.blantz.net` passes `/music/` on, without a sign-in. The
proxy has to leave `X-Forwarded-For` on what it passes (Apache's `mod_proxy` adds it by default):
its last entry is the visitor's address, which the limits per address count by.

## What may be made, and getting something removed

Since cluster-build#51 (`Safety`, `ReportController`, on app-commons' `SafetyCheck`, `Reports` and
`MakerRecords`; the same for Poster Maker, see its README):

- **Checked, from outside the home network only.** What a visitor types (a song's answers, a
  slideshow's title and wishes, a gift's names and note, a new name, a word to hear sung) is read
  by the router's `fast` model before anything is made and before the day's share is used. The
  lyrics the song model writes from it are read too, before the song is sung. So is the name a
  visitor makes things under (it is shown beside them: "by Ann"), before a song or slideshow is
  started under it, and a slideshow's title when it was not typed but taken from a file's name,
  from where a link ended up after its redirects, or from Apple Music. Every photo sent for
  a slideshow and every picture painted (covers, slides) is looked at by the router's `vision`
  model. Sexual content, graphic violence, hate and anything that puts a child at risk are
  refused with a sentence saying so; a check that can't be made refuses too. A recording a visitor
  sends is not checked: no model here listens for what it says.
- **Said on the page**: who will see what is made, only people who agreed, and how to get
  something removed.
- **Reported.** Every song, slideshow and gift page has "Report or remove this"; a reason is
  optional. It is hidden at once from everyone but the owner (the home network), in lists, by
  address, its sound, pictures and film, and a gift page that plays it. The owner sees it marked
  "reported" and deletes it or puts it back. `POST /api/{songs|shows|gifts}/{id}/report`,
  `DELETE` the same (owner), `GET /api/reports` (owner). 10 reports an hour per outside address.
  `creations_reported_total{app="music-maker"}` rises, and the Grafana alert "Creation reported"
  mails the owner.
- **Recorded.** The id, time, address, hashed browser key and kind of every song, slideshow and gift,
  in `safety.records-file`, 30 days, shown by no page but the owner's list of reports.
- Settings are `music-maker.safety.*` (`enabled`, `url`, `words-timeout-seconds`,
  `picture-timeout-seconds`, `reports-dir`, `reports-per-address-per-hour`, `records-file`,
  `record-days`); `enabled=false` turns only the checks off.

## Gifts

A finished song has "Send as a gift": a page of its own for the person it is for
(`/?gift=<id>`). It opens on a card with their name, who it is from and an optional note; "Open
your gift" then plays the song (cover, player, lyrics), or one of the song's own slideshows when
one was chosen; either way the song's lyrics are there as a picture, in a heart, with the record a
click away. The form offers the song's slideshows, or to make one first; a song's slideshow
has the same button. With `music-maker.public-url` set (`https://www.blantz.net/demo/music`), the link
starts there and opens for anyone, wherever the gift was made; without it the link is the address
of the page it was made on. A gift only points at its song and slideshow (`GiftStore`,
`<songs-dir>/gifts/<id>.json`), so it plays for as long as those are kept
(see "Who may change what"), and its link reaches only those who can reach this service. Anyone
may make a gift of any song.

The wizard also asks how much the song should tease its recipient (`Catalog.TEASINGS`, from none
to a full roast) and what it must leave out; both go to the lyric writer.

## Open for demonstrations

From outside the home network Music Maker is there to try out, not to keep things in (music-maker#3):

- **Making is through the demo address.** At `/music/` an outside visitor plays what is there
  and opens gift links; the page hides the making buttons, without a word about `/demo/music/`. Apache
  passes that on to the same app with the header `X-Demo`, and removes the header from everything
  else it receives (`cluster-build/ops/apache/demo.conf`). A `POST` from outside without it is
  answered 403. Renaming and deleting one's own are not `POST`s and work at either address.
  The demo address is the one given out: the home page and the READMEs link to it, and gift and
  slideshow links start with it (`music-maker.public-url`). Links made earlier, at `/music/`,
  still open.
- **A day's share.** All outside visitors together start `music-maker.demo.per-day` (20) songs
  and slideshows a day; after that the page says to come back tomorrow. The count is kept in
  `demo-day` beside the makers' folder, so a restart doesn't hand out the day again. 0 closes
  making from outside.
- **A moment of work.** Before a song or slideshow from outside the page asks `GET /api/proof`
  for a challenge and looks for a number whose SHA-256 with it starts with
  `music-maker.demo.proof-bits` (18) zero bits, which takes a browser a moment, and sends it as
  `X-Proof`. A challenge is good once and for ten minutes. It keeps a script from starting songs
  as fast as it can ask; no picture to solve, and no other company sees the visitor.
- **Kept a day for sure.** An outside song or slideshow is safe for
  `music-maker.keep.safe-hours` (24). After that it gives way, oldest first, when the shelf is
  full and a new one needs the room, and it goes after `keep.longest-days` (7) in any case
  (`Shelf`, every hour). A slideshow's MP4 goes after the first day and is made again when asked
  for.
- **A gift is kept 30 days.** A song or slideshow a gift page plays is kept
  `keep.gift-days` (30) from the gift's making; then the gift page goes, and what it played is
  held to the rule above. The gift page says its last day.
- **The page says so.** An outside visitor reads on the landing page and under a finished song or
  slideshow how long things are kept, and that anyone can see and play them until they are
  deleted.

None of this applies to the home network: no demo address, no day's share, no work, and what is
made there (and everything made before 2026-12-16) is kept until someone deletes it.

## The pieces

| File | What it does |
|---|---|
| `Catalog` | The choices the wizard offers (occasions, relationships, styles, tones, how much teasing, tempos, lengths, voices), served at `/api/choices`. A style carries the tags the music model is given; a tone carries words for the lyric writer and tags for the music model. Add or reword choices here only. |
| `SongRequest` | The wizard's answers, trimmed and capped. Only the two names are required. |
| `LyricsWriter` | The lyric prompt (`SYSTEM` rules + the answers + the sections for the chosen length) and the reading of the model's answer: title line, section headings normalized to `[Verse 1]`, markdown and typographic marks removed, at most four lines a section (two in the outro). Asks twice before giving up. |
| `SongSound` | What the music model gets: the style tags (style + voice + tone + tempo), the lyrics with names respelled the way they sound, and the song's length in seconds, worked out from the lyrics (two bars a line at the tempo and never over five seconds, an intro and an ending). |
| `MusicClient` | The router's `POST /v1/audio/music`: style, lyrics, length and tempo in, MP3 out. |
| `SongJobs` | Runs a song in the background; the job id is the song id. Jobs are forgotten an hour after they finish, or when their song is deleted or renamed. |
| `SongStore` | `<id>.mp3` and `<id>.json` in `music-maker.songs-dir`. Keeps `music-maker.max-songs` (100, everyone's together); `FairShare` starts no song there is no room for. Renames and removes a song. |
| `SongController` | `/api/choices`, `POST /api/songs`, `GET /api/songs` (with `by` and `mine`), `GET`, `PATCH` and `DELETE /api/songs/{id}`, `GET /api/songs/{id}/audio`, `GET /api/songs/{id}/cover`; for a song's maker, `GET /api/songs/{id}/answers` and `POST /api/songs/{id}/takes` ("Making a song again"). |
| `LyricsPicture`, `LyricsPictureController` | A song's lyrics as a picture to print (1600x2000 PNG, the title under it): `GET /api/songs/{id}/lyrics/heart` sets them row by row inside a heart, in capitals, at the largest type that lets the whole song in, with little hearts filling what is left of the tip; `.../lyrics/spiral` winds them like a record's groove from the rim in to a red label. Drawn in Java2D when asked for (about a second for the heart), by no model, so every word is the song's own; nothing is kept. Where each word goes (`fill`, `wind`) is worked out apart from the drawing, from how wide the face sets a text at size 1, so it is tested without a font. The page shows it on a card under the song's lyrics (`lyricsCard` in `app.js`); a gift page shows the heart without being asked, and a gift that plays a slideshow has the card under the slideshow. |
| `FairShare`, `Limits`, `WriteGuard` | What a visitor from outside may make ("A fair share for visitors"): `FairShare` decides, `Limits` are its settings, and `WriteGuard` is the filter that asks it before a request's body is read. `WriteGuard` also refuses, unread, a body that is not an upload and is larger than `music-maker.max-body-bytes` (64 KB; 413, or 411 for one sent in pieces without a length); the text fields beside a slideshow's files are held to the same size by Tomcat (`server.tomcat.max-http-form-post-size`, also a 413). |
| `NoSniff` | Sends `X-Content-Type-Options: nosniff` with every answer. |
| `Shelf`, `Keep`, `DemoUse` | "Open for demonstrations": `Shelf` knows which outside songs and slideshows may give way or are past their time and sweeps them every hour; `Keep` and `DemoUse` are the settings. The demo address, the day's share and the browser's work are asked for by `FairShare` and `WriteGuard`. |
| `Makers` | Who made each song and slideshow, and so who may rename or delete it: the visitor of the current request (key, name, whether it came straight from the home network), a file per creation, and which of a maker's own give way to a new one. |
| `ArtClient` | The router's `POST /v1/images/art`: a slide (1280x720) or a cover (1024x1024) from a prompt, PNG out. |
| `Transcriber` | The Whisper server's `POST /asr`: the words heard in a recording, for a painted slideshow of an uploaded recording. The recording is sent from its file, not from a copy in memory. |
| `CoverJobs` | Paints a song's cover in the background once the song is kept, and sets it into the MP3. A failure leaves the song as it was. |
| `ScenePlanner` | Asks `brainiac` what each painted slide shows: one art style for all, one scene per picture, and first who the people are and how they look at each time shown. Both answers are JSON of a set shape (`output_config.format`), which the router answers on its structured-output path: the system message is used, and the chat route's memory, knowledge base and web tools are not. A numbered list is still read if JSON doesn't come. |
| `OllamaChat` | Asks the lyrics model directly, through the router's gateway to its Ollama node (`/ollama/ultra128/api/chat`): the rules as the system message, the song's answers as the question, the model's real name with the router's `num_ctx` and thinking level for it. Lyrics are not asked on the router's chat routes: those run a keyword step before any model, and answers such as "make her laugh, she loves that picture of us" read like a request to paint, so the reply was a picture's address in place of lyrics. |
| `Question` | One question whose answer is JSON of a set shape, to the router's `/v1/messages`. Used for scene plans and the cast list. |
| `WaitingLine` | The line painted slideshows wait in: whose turn it is, and how many slideshows and pictures are ahead of each. In memory only: a restart empties it, as it ends the jobs. |
| `ShowJobs`, `ShowStore`, `ShowController` | Slideshows: `/api/shows` (multipart `POST` with `audio`, `audioUrl` or `songId`; list with `by` and `mine`; state with the timeline; rename, delete; audio, slides, video). |
| `Shared` | Makes Music Maker's beans from the shared library (`net.blantz:app-commons`): `Makers`, and the `GuardedFetcher` that downloads a slideshow's recording from a link: public `http(s)` addresses only, every redirect checked, at most 100 MB. |
| `GiftController`, `GiftStore`, `Gift` | Gift pages: `POST /api/gifts` (song, optional slideshow, from, note) and `GET /api/gifts/{id}` (what the page shows). |
| `Timeline` | Which picture shows when: equal segments, a one-second fade, pictures repeating so none stays much over 12 seconds (30 for painted ones, so those are normally seen once, in the words' order); each zooms in or out or pans, differently each time round. The page and the video both follow it. |
| `Media`, `Commands` | The ffmpeg and ffprobe calls: audio to MP3, pictures to JPEG, cover into the MP3, the slideshow video. A visitor's file is refused before ffmpeg sees it when it is text or begins like a list of other sources (`ffconcat`, `#EXTM3U`, anything in angle brackets); ffmpeg opens local files only for it, and only as the kinds `music-maker.ffmpeg-formats` names (set since 2026-12-30; `application.properties` says what was tried). |
| `frontend/` | The page (vanilla JS, Vite, Vitest): `src/app.js` is the landing page and the song's questions (`STEPS` is the list of pages), `src/show.js` the slideshow's questions (`PAGES`) and player, `src/gift.js` the gift pages, `src/ui.js` what they share (panels, relative paths, the maker's key and name, the lists' rows with rename and delete). Answers and a song or slideshow in progress are kept in `localStorage`, so a reload carries on. Spock's palette and typefaces. |

## Tuning how good the songs are

- **Lyrics**: `LyricsWriter.SYSTEM` (the rules) `Catalog.TONES` (what each tone asks for) and `Catalog.TEASINGS` (how far the teasing goes).
  The lyric model is `music-maker.lyrics-model` (`cluster.model.brainiac`, by its Ollama name);
  `music-maker.lyrics-max-tokens` also covers the model's thinking.
- **Sound**: each style's `tags` in `Catalog.STYLES`; `SongSound.style` adds voice, tone and tempo.
- **Model**: which ACE-Step models the server loads is `cluster-build/ops/music/install.sh`
  (the 2B sft model, rendered in 50 steps, and the 1.7B planner; the XL model and 4B planner were tried on the Studio on
  2026-12-04 and need about 70 GB, more than it has).
- **Names sung wrong**: the "sounds like" page; `SongSound.sung` swaps the spelling in the lyrics
  the model sings, never in the lyrics shown. "Hear it sung" on that page plays about 12 seconds
  of the music model singing the name, or how it was written to sound (`POST /api/sounds`,
  `SoundController`: made like a song, through the router, one clip at a time, not kept; about
  12 seconds, or 50 when the music model has to load first). It is one take over a plain backing, so the song itself can still differ.

## Build, run, deploy

```bash
./gradlew check                  # Spotless, PMD, tests + 95% coverage (Java and the page)
./gradlew bootJar && ./run.sh    # http://localhost:8085
cd frontend && npm run dev       # the page with hot reload on :5175, API proxied to :8085
../cluster-build/ops/container-deploy.sh music-maker   # to mini1 (a container; deploy.sh is not used)
```

Settings are `music-maker.*` in `application.properties`; hosts come from
`~/ai-env/cluster/cluster.properties` (`cluster.router.url`, `cluster.music.url`, and for the
lyrics `cluster.ollama.ultra128.gateway-url`, `cluster.model.brainiac`, `cluster.num-ctx.brainiac`,
`cluster.effort.brainiac`).

## Licence

This project is licensed under the GNU General Public License, version 3 or later (GPL-3.0-or-later). See [LICENSE](LICENSE).
