package com.lantz.musicmaker;

/**
 * A song's words.
 *
 * @param title the song's title
 * @param text the lyrics, one line per sung line, with section tags such as {@code [Chorus]}
 */
public record Lyrics(String title, String text) {}
