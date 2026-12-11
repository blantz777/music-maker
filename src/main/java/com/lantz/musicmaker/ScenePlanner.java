package com.lantz.musicmaker;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lantz.cloudchat.AnthropicMessagesChatProvider;
import com.lantz.cloudchat.CloudChatProvider;
import com.lantz.cloudchat.CloudChatRequest;
import com.lantz.cloudchat.CloudHttp;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Decides what a slideshow's painted pictures show: the lyrics model (the router's {@code brainiac}
 * route) reads what the audio is about and describes one scene per picture, in one art style so the
 * pictures belong together.
 */
@Service
public class ScenePlanner {

  /** What the model is told about the job, whatever the slideshow. */
  static final String SYSTEM =
      """
      You plan the pictures of a slideshow that plays along with a song or another recording.
      An image model paints each picture from your description alone.
      Rules:
      - First line: "Style: " and one art style for every picture (medium, palette, mood), in
        under 20 words.
      - Then one line per picture, numbered "1." and up, in the order they are shown.
      - Each description is one sentence of 15 to 30 words about what is seen: the place, the
        light, the things in it. Follow what the words are about, from start to end.
      - When the request says what the pictures should bring out, let that decide their subjects,
        setting and look, and let the words decide the order.
      - The words may name people and places. Never copy a name into a description: a named
        person becomes "a woman", "an older man", "two friends", "a child".
      - No numbers, ages, years or dates in a description.
      - Nothing with writing on it: no cards, signs, neon, banners, labels, books or captions.
      - Describe only what a camera would see. No narrator, no "symbolizing", no feelings named.
      - Each picture is one single scene: no collage, split frame or montage.
      Nothing else: no titles, no bullet points, no notes before or after.
      Example of a whole answer for two pictures:
      Style: soft watercolor, warm morning colours, gentle and nostalgic
      1. A red kayak rests on the bank of a calm creek at sunrise, mist over the water and tall corn behind it.
      2. Two friends laugh at a kitchen table under a hanging lamp, a slightly burnt pizza steaming between them.
      """;

  /** Ends every request: the model follows the format better when it is the last thing it reads. */
  static final String FORMAT =
      "\n\nAnswer with the Style line, then one numbered line per picture, and nothing else."
          + " Remember: no names of people, no numbers, nothing with writing on it.";

  /** Comes before what the user wants the pictures to bring out. */
  static final String WISHES = "\n\nWhat the pictures should bring out:\n";

  /** Added to every picture: image models like to write on things. */
  static final String NO_WORDS = " No words or letters anywhere in the picture.";

  /** Longest text about the audio that is sent. */
  static final int ABOUT_MAX = 4000;

  /** A description is cut to this many words: the image model reads about that much. */
  static final int WORDS_MAX = 60;

  /** A numbered line with fewer words than this is a heading, and its description follows it. */
  static final int HEADING_WORDS = 6;

  private static final Pattern STYLE = Pattern.compile("(?i)^\\W*style\\W*:\\s*(.+?)\\s*$");
  private static final Pattern SCENE =
      Pattern.compile(
          "(?i)^\\W*(?:(?:picture|scene|image|slide)\\s*)?\\d+\\s*(?:[.):–—-]\\s*(.*))?$");

  /** A capitalized word inside a line: in lyrics, most often a name. */
  private static final Pattern NAMED = Pattern.compile("(?<=[\\p{L},;] )\\p{Lu}\\p{Ll}+");

  /** A number, with what is written onto it (27, 1999, 3rd, 2,000). */
  private static final Pattern NUMBER = Pattern.compile("\\b\\d[\\d,.]*(?:st|nd|rd|th)?\\b\\s*");

  /** Capitalized inside a line of lyrics without being a name. */
  private static final Set<String> PLAIN =
      Set.of(
          "You", "We", "He", "She", "They", "It", "And", "But", "The", "An", "My", "Your", "Our",
          "Oh", "When", "What", "Through", "Right", "Even", "Now", "In", "On", "To", "For", "With",
          "That", "This", "So", "If", "All", "Let", "Still", "Then", "Just", "No", "Yes");

  private static final Pattern LABEL =
      Pattern.compile("^[-•\\s]*(?:[A-Za-z][A-Za-z ]{0,24}:\\s*)?");

  private final MusicMakerProperties props;
  private final CloudChatProvider provider;

  /**
   * Creates the planner.
   *
   * @param props where the model is
   * @param mapper the shared Jackson mapper
   */
  @Autowired
  public ScenePlanner(final MusicMakerProperties props, final ObjectMapper mapper) {
    this(
        props,
        new AnthropicMessagesChatProvider(
            "Scenes API",
            props.lyricsUrl(),
            props.lyricsApiKey(),
            Duration.ofSeconds(props.lyricsTimeoutSeconds()),
            Map.of(),
            new CloudHttp(mapper)));
  }

  ScenePlanner(final MusicMakerProperties props, final CloudChatProvider provider) {
    this.props = props;
    this.provider = provider;
  }

  /**
   * Plans a slideshow's pictures.
   *
   * @param title the slideshow's title
   * @param about what the audio is about: a song's lyrics, the words heard in a recording, or the
   *     user's description
   * @param wishes what the user wants the pictures to bring out, beside what the audio is about;
   *     empty for none
   * @param count how many pictures are wanted
   * @return what each picture shows, ready for the image model; at most {@code count}, at least one
   * @throws RuntimeException if the model can't be reached or describes no picture
   */
  public List<String> plan(
      final String title, final String about, final String wishes, final int count) {
    final String text = about.substring(0, Math.min(about.length(), ABOUT_MAX));
    final String prompt =
        "Title: "
            + title
            + "\nPictures wanted: "
            + count
            + "\n\nWhat it is about:\n"
            + text
            + (wishes.isEmpty() ? "" : WISHES + wishes)
            + FORMAT;
    final List<String> scenes =
        parse(
            provider.answer(
                CloudChatRequest.of(props.lyricsModel(), SYSTEM, List.of(), prompt)
                    .withMaxTokens(props.lyricsMaxTokens())),
            count);
    if (scenes.isEmpty()) throw new IllegalStateException("scenes: the model described none");
    final Set<String> names = names(text);
    return scenes.stream().map(scene -> scrub(scene, names)).toList();
  }

  /**
   * The names in a text: its words that are capitalized inside a line, common words left out.
   *
   * @param text a song's lyrics or the words heard in a recording
   * @return the names, in order
   */
  static Set<String> names(final String text) {
    final Set<String> names = new TreeSet<>();
    final Matcher named = NAMED.matcher(text);
    while (named.find()) {
      if (!PLAIN.contains(named.group())) names.add(named.group());
    }
    return names;
  }

  /**
   * Takes out of a picture's description what the image model would write into the picture: the
   * names (the model is told to leave them out, and sometimes doesn't) and any number.
   *
   * @param scene a picture's description
   * @param names the names in the words the pictures follow
   * @return the description with "the person" for each name and no numbers
   */
  static String scrub(final String scene, final Set<String> names) {
    String clean = NUMBER.matcher(scene).replaceAll("");
    for (final String name : names) {
      clean = clean.replaceAll("\\b" + Pattern.quote(name) + "\\b", "the person");
    }
    return clean;
  }

  /**
   * Reads the model's answer: the style line, then the numbered scenes, each given the style. A
   * model that writes a brief per picture instead (a numbered heading, then lines of detail) is
   * read too: the lines under the heading become the description.
   */
  static List<String> parse(final String answer, final int count) {
    String style = "";
    final List<StringBuilder> scenes = new ArrayList<>();
    final List<String> headings = new ArrayList<>();
    boolean open = false;
    for (final String raw : answer.lines().toList()) {
      final String line =
          raw.replace('\u00a0', ' ')
              .replace('\u202f', ' ')
              .replace('\u2011', '-')
              .replaceAll("[*#`\"“”_]", "")
              .strip();
      final Matcher styled = STYLE.matcher(line);
      final Matcher scene = SCENE.matcher(line);
      if (styled.matches()) {
        style = styled.group(1);
      } else if (scene.matches()) {
        final String text = scene.group(1) == null ? "" : scene.group(1).strip();
        final boolean heading = text.split("\\s+").length < HEADING_WORDS;
        scenes.add(new StringBuilder());
        headings.add(text);
        open = heading;
      } else if (open) {
        final String detail = LABEL.matcher(line).replaceFirst("").strip();
        if (!detail.isEmpty()) scenes.getLast().append(' ').append(detail);
      }
    }
    final String suffix = (style.isEmpty() ? "" : " Style: " + style + ".") + NO_WORDS;
    final List<String> found = new ArrayList<>();
    for (int i = 0; i < scenes.size() && found.size() < count; i++) {
      // A short numbered line with nothing under it was the description after all.
      final String detail = scenes.get(i).toString().strip();
      final String text = detail.isEmpty() ? headings.get(i) : detail;
      if (!text.isEmpty()) found.add(cut(text) + suffix);
    }
    return found;
  }

  /** The first {@link #WORDS_MAX} words. */
  private static String cut(final String text) {
    final String[] all = text.split("\\s+");
    return String.join(" ", java.util.Arrays.copyOf(all, Math.min(all.length, WORDS_MAX)));
  }
}
