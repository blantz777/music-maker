package com.lantz.musicmaker;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The {@code music-maker.demo.*} settings. Music Maker is open to the outside for demonstrations: a
 * visitor from outside makes something only through the demo address (the reverse proxy marks those
 * requests, {@link com.lantz.appcommons.DemoMark}), only so many a day are made that way, and each
 * costs the browser a moment of work so that a script can't make them as fast as it can ask.
 *
 * @param perDay how many songs and slideshows together all visitors from outside start in a day; 0
 *     closes making from outside
 * @param proofBits how much work a browser does before a song or slideshow from outside is started:
 *     the zero bits its answer's hash starts with (each one more doubles the work); 0 asks for none
 * @param link where the plain address sends a visitor who wants to make something, from the page
 */
@ConfigurationProperties(prefix = "music-maker.demo")
public record DemoUse(
    @DefaultValue("20") int perDay,
    @DefaultValue("18") int proofBits,
    @DefaultValue("../demo/music/") String link) {}
