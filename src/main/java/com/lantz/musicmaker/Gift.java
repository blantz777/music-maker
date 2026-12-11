package com.lantz.musicmaker;

import java.time.Instant;

/**
 * A song given to someone: what its gift page shows before the song plays.
 *
 * @param id the gift's id, which is in the page's link
 * @param songId the song given
 * @param showId the slideshow that plays with it, or empty for the song alone
 * @param from who it is from, as shown on the page
 * @param note the giver's words to the person it is for; may be empty
 * @param created when the gift page was made
 */
public record Gift(
    String id, String songId, String showId, String from, String note, Instant created) {}
