package com.lantz.musicmaker;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The {@code music-maker.*} settings that hold visitors from outside the home network to a fair
 * share ({@link FairShare}).
 *
 * @param maxPerAddressPerHour how many songs and slideshows together one outside address may start
 *     in an hour, whatever keys it sends
 * @param maxWritesPerAddressPerHour how many requests that change or make anything (a name sung, a
 *     gift page, an MP4, a rename, a delete, the songs and slideshows too) one outside address may
 *     send in an hour
 * @param maxWaiting how many songs, and how many slideshows, may be in the making at once
 * @param maxWaitingPerMaker how many of those may be one maker's
 * @param maxVideosWaiting how many MP4s may be asked for at once; one is made at a time
 * @param maxGifts how many gift pages are kept; the oldest go when a new one is made
 * @param maxUploadBytesWaiting how much uploaded audio and photos may wait on disk for their
 *     slideshows before another upload is refused
 */
@ConfigurationProperties(prefix = "music-maker")
public record Limits(
    @DefaultValue("6") int maxPerAddressPerHour,
    @DefaultValue("60") int maxWritesPerAddressPerHour,
    @DefaultValue("6") int maxWaiting,
    @DefaultValue("2") int maxWaitingPerMaker,
    @DefaultValue("3") int maxVideosWaiting,
    @DefaultValue("500") int maxGifts,
    @DefaultValue("2147483648") long maxUploadBytesWaiting) {}
