package com.lantz.musicmaker;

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
