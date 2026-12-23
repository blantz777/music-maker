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
 * How what visitors send is checked, reported and recorded ({@code music-maker.safety.*},
 * cluster-build#51).
 *
 * @param enabled whether words, photos, written lyrics and painted pictures from outside are
 *     checked at all
 * @param url the router's chat endpoint, where the checking models are asked
 * @param wordsTimeoutSeconds how long a check of the words may take
 * @param pictureTimeoutSeconds how long a check of one picture may take, waiting in the vision
 *     model's line included
 * @param reportsDir where the reports of songs, slideshows and gift pages are kept
 * @param recordsFile the file that records who made what
 * @param recordDays how many days a record is kept
 * @param reportsPerAddressPerHour how many creations one outside address may report in an hour
 */
@ConfigurationProperties(prefix = "music-maker.safety")
public record SafetyUse(
    @DefaultValue("true") boolean enabled,
    @DefaultValue("http://localhost:8080/v1/chat/completions") String url,
    @DefaultValue("30") long wordsTimeoutSeconds,
    @DefaultValue("300") long pictureTimeoutSeconds,
    @DefaultValue("reports") String reportsDir,
    @DefaultValue("records/records.jsonl") String recordsFile,
    @DefaultValue("30") int recordDays,
    @DefaultValue("10") int reportsPerAddressPerHour) {}
