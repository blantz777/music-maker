package com.lantz.musicmaker;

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
    @DefaultValue("10") int maxSongs) {}
