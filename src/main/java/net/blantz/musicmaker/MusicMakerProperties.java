/*
 * Copyright (C) 2026 Brian Lantz
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A
 * PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with
 * this program. If not, see <https://www.gnu.org/licenses/>.
 */
package net.blantz.musicmaker;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The {@code music-maker.*} settings.
 *
 * @param lyricsUrl the Anthropic Messages endpoint that writes the lyrics (the router's)
 * @param lyricsApiKey its API key (the router ignores it)
 * @param lyricsModel the model or router route that writes the lyrics
 * @param lyricsMaxTokens the longest lyrics answer
 * @param lyricsTimeoutSeconds how long the lyrics may take
 * @param musicUrl the endpoint that plays the song (the router's {@code /v1/audio/music})
 * @param musicTimeoutSeconds how long the song may take
 * @param songsDir where finished songs are kept
 * @param maxSongs how many finished songs are kept; the oldest go when a new one is saved
 * @param artUrl the endpoint that paints covers and slides (the router's {@code /v1/images/art})
 * @param artTimeoutSeconds how long one picture may take
 * @param showsDir where slideshows are kept, a folder each
 * @param maxShows how many slideshows are kept; the oldest go when a new one is saved
 * @param maxSlides the most pictures painted for one slideshow
 * @param maxPhotos the most photos taken for one slideshow
 * @param ffmpeg the ffmpeg program (audio and photo conversion, cover art, the MP4)
 * @param ffprobe the ffprobe program (an audio file's length)
 * @param whisperUrl the Whisper speech-to-text server, which hears a recording's words
 * @param whisperTimeoutSeconds how long hearing one recording may take
 */
@ConfigurationProperties(prefix = "music-maker")
public record MusicMakerProperties(
    @DefaultValue("http://localhost:8080/v1/messages") String lyricsUrl,
    @DefaultValue("local") String lyricsApiKey,
    @DefaultValue("brainiac") String lyricsModel,
    @DefaultValue("1500") int lyricsMaxTokens,
    @DefaultValue("180") long lyricsTimeoutSeconds,
    @DefaultValue("http://localhost:8080/v1/audio/music") String musicUrl,
    @DefaultValue("900") long musicTimeoutSeconds,
    @DefaultValue("songs") String songsDir,
    @DefaultValue("10") int maxSongs,
    @DefaultValue("http://localhost:8080/v1/images/art") String artUrl,
    @DefaultValue("1200") long artTimeoutSeconds,
    @DefaultValue("shows") String showsDir,
    @DefaultValue("10") int maxShows,
    @DefaultValue("8") int maxSlides,
    @DefaultValue("40") int maxPhotos,
    @DefaultValue("ffmpeg") String ffmpeg,
    @DefaultValue("ffprobe") String ffprobe,
    @DefaultValue("http://localhost:9000") String whisperUrl,
    @DefaultValue("600") long whisperTimeoutSeconds) {}
