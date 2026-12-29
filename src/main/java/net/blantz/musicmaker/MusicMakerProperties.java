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
 * @param lyricsGatewayUrl the router's gateway to the Ollama node whose model writes the lyrics
 *     ({@code .../ollama/ultra128})
 * @param lyricsModel the model that writes the lyrics, by its Ollama name (not a router route)
 * @param lyricsNumCtx that model's context window, the same one the router sends for it
 * @param lyricsThink how much the model thinks first: "true", "false", a level, or blank
 * @param lyricsMaxTokens the longest lyrics answer, the model's thinking included
 * @param lyricsTimeoutSeconds how long the lyrics may take
 * @param scenesUrl the Anthropic Messages endpoint that plans a slideshow's pictures (the router's)
 * @param scenesApiKey its API key (the router ignores it)
 * @param scenesModel the model or router route that plans the pictures
 * @param scenesMaxTokens the longest plan
 * @param scenesTimeoutSeconds how long a plan may take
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
 * @param maxRecordingSeconds the longest recording a slideshow is made for
 * @param ffmpegFormats the kinds of file (ffmpeg's demuxer names, with commas between) ffmpeg may
 *     read a visitor's file as; blank for any
 */
@ConfigurationProperties(prefix = "music-maker")
public record MusicMakerProperties(
    @DefaultValue("http://localhost:8080/ollama/ultra128") String lyricsGatewayUrl,
    @DefaultValue("gpt-oss:120b") String lyricsModel,
    @DefaultValue("32768") int lyricsNumCtx,
    @DefaultValue("") String lyricsThink,
    @DefaultValue("8192") int lyricsMaxTokens,
    @DefaultValue("180") long lyricsTimeoutSeconds,
    @DefaultValue("http://localhost:8080/v1/messages") String scenesUrl,
    @DefaultValue("local") String scenesApiKey,
    @DefaultValue("brainiac") String scenesModel,
    @DefaultValue("1500") int scenesMaxTokens,
    @DefaultValue("180") long scenesTimeoutSeconds,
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
    @DefaultValue("600") long whisperTimeoutSeconds,
    @DefaultValue("1200") long maxRecordingSeconds,
    @DefaultValue("") String ffmpegFormats) {}
