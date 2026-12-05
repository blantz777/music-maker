package com.lantz.musicmaker;

import java.time.Instant;

/**
 * A finished song, as kept on disk beside its MP3.
 *
 * @param id the song's id
 * @param title its title
 * @param lyrics its lyrics, as shown
 * @param style the style tags the music model was given
 * @param request the wizard's answers it was made from
 * @param created when it was finished
 */
public record Song(
    String id, String title, String lyrics, String style, SongRequest request, Instant created) {}
