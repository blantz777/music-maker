package com.lantz.musicmaker;

import java.time.Instant;

/**
 * A finished slideshow, as kept on disk beside its audio and pictures.
 *
 * @param id the slideshow's id
 * @param title its title
 * @param songId the Music Maker song it plays, or empty for uploaded audio
 * @param seconds the audio's length
 * @param slides how many pictures it has
 * @param painted whether the pictures were painted for it (false: the user's own photos)
 * @param created when it was finished
 */
public record Show(
    String id,
    String title,
    String songId,
    double seconds,
    int slides,
    boolean painted,
    Instant created) {}
