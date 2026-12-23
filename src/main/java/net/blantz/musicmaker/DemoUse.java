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
 * The {@code music-maker.demo.*} settings. Music Maker is open to the outside for demonstrations: a
 * visitor from outside makes something only through the demo address (the reverse proxy marks those
 * requests, {@link net.blantz.appcommons.DemoMark}), only so many a day are made that way, and each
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
