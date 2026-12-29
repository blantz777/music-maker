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

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.blantz.cloudchat.AnthropicMessagesChatProvider;
import net.blantz.cloudchat.CloudChatProvider;
import net.blantz.cloudchat.CloudHttp;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Decides what a slideshow's painted pictures show: the strong model (the router's {@code brainiac}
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
      Answer in JSON: "style", and "pictures" with a "time" and a "scene" each.
      - "style": one art style for every picture (medium, palette, mood), in under 20 words.
      - "pictures": one entry per picture wanted, in the order they are shown.
      - "scene": one sentence of 15 to 30 words about what is seen: the place, the light, the
        things in it. Follow what the words are about, from start to end.
      - When the request says what the pictures should bring out, let that decide their subjects,
        setting and look, and let the words decide the order.
      - The words may name people and places. Never copy a name into a scene: a named person
        becomes "a woman", "an older man", "two friends", "a child".
      - When the request lists times and their people: "time" is the number of the time the
        picture shows. Tell the story in order: the first pictures show the earliest time, the
        last pictures the latest, and every time gets a fair share of the pictures. Name each
        person in a scene by the names listed for that time ("the woman and the man", never "the
        couple", "the family" or "they", and never another word for them such as "the teenage
        boy" or "a grandchild") and show nobody who is not listed for that time. Do not
        put everyone in every picture: most pictures show one or two people. Do not say how a
        person looks, their hair or their age: that is added afterwards.
      - Without listed times, "time" is 1.
      - No numbers, ages, years or dates in a scene.
      - Nothing with writing on it: no cards, signs, neon, banners, labels, books or captions.
      - Describe only what a camera would see. No narrator, no "symbolizing", no feelings named.
      - Each picture is one single scene: no collage, split frame or montage.
      """;

  /** What the model is told when it lists the people a description of the pictures mentions. */
  static final String CAST_SYSTEM =
      """
      You list the people a description mentions and how each one looks, for the painter of a
      slideshow. Answer in JSON: "times", each with "when" and its "people", each a "name" and
      "looks".
      - "times": the times the pictures show, earliest first. One time, "now", unless the
        description or the words of the recording say that years pass; then two: the earlier one
        ("twenty-seven years ago") and "now".
      - "people": everyone alive at that time. "name" is a plain role: the woman, the man, the
        boy, the son, the grandmother. Never a personal name, no two people with the same name,
        and a person keeps the same name in every time.
      - "looks": the age as a span in words (in her early fifties, about twelve years old), hair,
        skin tone, build, and anything else the description says about how they look. Only what
        is said: leave out what is not, and never write "not specified". No digits.
      - Work out which time the description's ages belong to, and every person's age in the other
        time by adding or subtracting the years. Leave a person out of a time in which they were
        not yet born.
      - Give each person's full looks again in every time, hair included: the same hair, with
        gray in it past sixty ("short blond hair turning gray").
      - Use only what the description says about looks. Leave out places, styles and everything
        else.
      - If the description says nothing about how any person looks, "times" is empty.
      """;

  /** The shape of the plan's answer, which the router holds the model to. */
  static final Map<String, Object> PLAN_SCHEMA =
      object(
          Map.of(
              "style",
              Map.of("type", "string"),
              "pictures",
              array(
                  object(
                      Map.of(
                          "time", Map.of("type", "integer"), "scene", Map.of("type", "string"))))));

  /** The shape of the cast's answer. */
  static final Map<String, Object> CAST_SCHEMA =
      object(
          Map.of(
              "times",
              array(
                  object(
                      Map.of(
                          "when",
                          Map.of("type", "string"),
                          "people",
                          array(
                              object(
                                  Map.of(
                                      "name",
                                      Map.of("type", "string"),
                                      "looks",
                                      Map.of("type", "string")))))))));

  /** Comes before the times the pictures show and who is in each. */
  static final String TIMES = "\n\nThe times and their people:";

  /** Comes before the recording's words in the question about the cast. */
  static final String WORDS = "\n\nThe words of the recording, only to tell whether years pass:\n";

  /** The most of the recording's words that go with the question about the cast. */
  static final int CAST_WORDS_MAX = 1500;

  private static final ObjectMapper JSON = new ObjectMapper();

  private static final Pattern YOUNG =
      Pattern.compile("(?i)\\b(?:((?:grand)?son|boy|nephew)|(?:grand)?daughter|girl|niece)$");

  private static final Pattern ADULT =
      Pattern.compile("(?i)(?:(twent|thirt)|(fort|fift)|sixt|sevent|eight|ninet)(?:y|ies)");

  private static final Pattern UNSAID =
      Pattern.compile("(?i)\\b(not|un)\\s*(specified|given|stated|mentioned|described|known)\\b");

  /** A time the pictures show and the people in it, each as "the woman: short blond hair". */
  record Time(String when, List<String> people) {}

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

  private static final Logger LOG = LoggerFactory.getLogger(ScenePlanner.class);

  /** The most of a description that is added to a picture when nobody could be listed. */
  private static final int ASKED_MAX = 400;

  /** A word that says a picture shows somebody. */
  private static final Pattern SOMEBODY =
      Pattern.compile(
          "(?i)\\b(wom[ae]n|m[ae]n|couple|people|person|child|children|kids?|boys?|girls?|baby"
              + "|babies|son|daughter|mother|father|parents?|husband|wife|family|friends?"
              + "|brother|sister|grand\\w+|she|he|her|his|him|they|their|them)\\b");

  private static final String[] ONES = {
    "zero",
    "one",
    "two",
    "three",
    "four",
    "five",
    "six",
    "seven",
    "eight",
    "nine",
    "ten",
    "eleven",
    "twelve",
    "thirteen",
    "fourteen",
    "fifteen",
    "sixteen",
    "seventeen",
    "eighteen",
    "nineteen"
  };

  private static final String[] TENS = {
    "", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety"
  };

  private static final Pattern DECADE = Pattern.compile("\\b([2-9])0'?s\\b");

  private static final Pattern SMALL = Pattern.compile("\\b\\d{1,2}\\b");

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
            props.scenesUrl(),
            props.scenesApiKey(),
            Duration.ofSeconds(props.scenesTimeoutSeconds()),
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
    final List<Time> times = wishes.isEmpty() ? List.<Time>of() : castOf(wishes, text);
    // Nobody listed although the description speaks of people: the pictures of people get the
    // description itself, so what was asked still reaches every one of them.
    final List<String> asked =
        SOMEBODY.matcher(wishes).find()
            ? List.of(
                "as asked: "
                    + spelled(wishes.substring(0, Math.min(wishes.length(), ASKED_MAX)))
                        .replaceAll("[\\s.]+$", ""))
            : List.<String>of();
    final StringBuilder prompt =
        new StringBuilder("Title: ")
            .append(title)
            .append("\nPictures wanted: ")
            .append(count)
            .append("\n\nWhat it is about:\n")
            .append(text)
            .append(wishes.isEmpty() ? "" : WISHES + wishes);
    if (!times.isEmpty()) prompt.append(TIMES);
    for (int i = 0; i < times.size(); i++) {
      prompt
          .append("\nTime ")
          .append(i + 1)
          .append(", ")
          .append(times.get(i).when())
          .append(": ")
          .append(String.join(", ", roles(times.get(i).people())));
    }
    final List<String> scenes =
        scenes(
            provider.answer(
                Question.shaped(
                    props.scenesModel(),
                    SYSTEM,
                    prompt.toString(),
                    props.scenesMaxTokens(),
                    PLAN_SCHEMA)),
            count,
            times,
            asked);
    if (scenes.isEmpty()) throw new IllegalStateException("scenes: the model described none");
    final Set<String> names = new HashSet<>(names(text));
    names.addAll(names(wishes));
    return scenes.stream().map(scene -> scrub(scene, names)).toList();
  }

  /**
   * The cast, asked for a second time when the first answer lists nobody though people are named.
   */
  private List<Time> castOf(final String wishes, final String words) {
    final List<Time> cast = cast(wishes, words);
    return cast.isEmpty() && SOMEBODY.matcher(wishes).find() ? cast(wishes, words) : cast;
  }

  /**
   * The people a description mentions and how they look, at each time the pictures show. The
   * planner describes a person once at most and the image model sees one picture's description at a
   * time, so this is what keeps them alike from picture to picture, and lets them age when the
   * years pass.
   *
   * @param wishes what the user wants the pictures to bring out
   * @param words what the audio is about, to tell whether years pass
   * @return the times, earliest first; empty when nobody's looks are described
   */
  List<Time> cast(final String wishes, final String words) {
    final String answer =
        provider.answer(
            Question.shaped(
                props.scenesModel(),
                CAST_SYSTEM,
                "The description:\n"
                    + spelled(wishes)
                    + WORDS
                    + words.substring(0, Math.min(words.length(), CAST_WORDS_MAX)),
                props.scenesMaxTokens(),
                CAST_SCHEMA));
    final List<Time> times = new ArrayList<>();
    // What was last said of each person beside the age, for a later time that gives the age only.
    final Map<String, String> kept = new HashMap<>();
    boolean described = false;
    for (final JsonNode time : read(answer).path("times")) {
      final List<String> people = new ArrayList<>();
      for (final JsonNode person : time.path("people")) {
        final String name = person.path("name").asText("").replace(':', ' ').strip();
        final String told = said(person.path("looks").asText(""));
        if (name.isEmpty()) continue;
        final boolean more = told.contains(", ");
        if (more) kept.put(name, told.substring(told.indexOf(", ") + 2));
        final String looks =
            more || told.isEmpty() || !kept.containsKey(name) ? told : told + ", " + kept.get(name);
        people.add(looks.isEmpty() ? name : name + ": " + looks);
        described |= !looks.isEmpty();
      }
      if (!people.isEmpty()) times.add(new Time(time.path("when").asText("").strip(), people));
    }
    // How much, not what: a visitor's description and the model's answer stay out of the log.
    LOG.info(
        "cast: {} characters described, {} characters answered, {} times",
        wishes.length(),
        answer.length(),
        times.size());
    return described ? times : List.of();
  }

  /**
   * A picture's description with how its people look, ready for the image model. A son or a
   * granddaughter of twenty or more is called by their age instead ("the young man"): the image
   * model paints "the grandson" as a child whatever age follows.
   */
  private static String painted(final String scene, final List<String> cast) {
    String text = scene + looks(scene, cast);
    for (final String entry : cast) {
      final String[] parts = entry.split(":", 2);
      final Matcher young = YOUNG.matcher(parts[0]);
      final Matcher adult = ADULT.matcher(parts.length < 2 ? "" : parts[1]);
      if (young.find() && adult.find()) {
        final String age =
            adult.group(1) != null ? "young " : adult.group(2) != null ? "middle-aged " : "older ";
        text =
            text.replaceAll(
                "(?i)\\b" + Pattern.quote(young.group()) + "\\b",
                age + (young.group(1) == null ? "woman" : "man"));
      }
    }
    return text;
  }

  /** A person's looks without the parts that only say something wasn't said, numbers in words. */
  private static String said(final String looks) {
    final List<String> parts = new ArrayList<>();
    for (final String part : spelled(looks).replace('\u2011', '-').split(",")) {
      if (!part.isBlank() && !UNSAID.matcher(part).find()) parts.add(part.strip());
    }
    return String.join(", ", parts);
  }

  /** The JSON in an answer; an empty object when there is none. */
  private static JsonNode read(final String answer) {
    final int from = answer.indexOf('{');
    try {
      // What follows the JSON, a closing code fence for one, is not read.
      return from < 0 ? JSON.createObjectNode() : JSON.readTree(answer.substring(from));
    } catch (final JsonProcessingException e) {
      return JSON.createObjectNode();
    }
  }

  /**
   * The pictures in the planner's answer, each with its style and how its people look at its time.
   * An answer that isn't the JSON asked for is read as the numbered list models write unasked, with
   * the people as they are at the last time.
   */
  static List<String> scenes(
      final String answer, final int count, final List<Time> times, final List<String> asked) {
    final JsonNode root = read(answer);
    final JsonNode pictures = root.path("pictures");
    if (pictures.isEmpty()) {
      return parse(answer, count, times.isEmpty() ? asked : times.getLast().people());
    }
    final String style = root.path("style").asText("").strip().replaceAll("\\.+$", "");
    final String suffix = (style.isEmpty() ? "" : " Style: " + style + ".") + NO_WORDS;
    final List<String> found = new ArrayList<>();
    for (int i = 0; i < pictures.size() && found.size() < count; i++) {
      final String shown =
          cut(pictures.get(i).path("scene").asText("").replace('\u2011', '-').strip());
      if (shown.isEmpty()) continue;
      final int time = pictures.get(i).path("time").asInt(0);
      // A time the answer doesn't give is taken from where the picture stands in the show.
      final List<String> people =
          times.isEmpty()
              ? asked
              : times
                  .get(
                      time >= 1 && time <= times.size()
                          ? time - 1
                          : i * times.size() / pictures.size())
                  .people();
      found.add(painted(shown, people) + suffix);
    }
    return found;
  }

  /** The names of a cast's entries: "the woman", "the man". */
  private static List<String> roles(final List<String> cast) {
    return cast.stream().map(entry -> entry.split(":")[0]).toList();
  }

  /**
   * Numbers under a hundred and decades ("30s") as words, so an age is kept where digits can't be.
   */
  static String spelled(final String text) {
    // "her 30s" first: thirties.
    final String decades =
        DECADE
            .matcher(text)
            .replaceAll(m -> TENS[Integer.parseInt(m.group(1))].replaceAll("y$", "ies"));
    return SMALL
        .matcher(decades)
        .replaceAll(
            m -> {
              final int n = Integer.parseInt(m.group());
              return n < 20 ? ONES[n] : TENS[n / 10] + (n % 10 == 0 ? "" : "-" + ONES[n % 10]);
            });
  }

  /**
   * How the people in a picture look: the cast's entries whose person the description names, or all
   * of them when it shows somebody without naming one.
   */
  private static String looks(final String scene, final List<String> cast) {
    final List<String> shown =
        cast.stream()
            .filter(entry -> entry.contains(":"))
            .filter(
                entry -> {
                  final String[] who = entry.split(":")[0].split("\\s+");
                  return Pattern.compile("(?i)\\b" + Pattern.quote(who[who.length - 1]) + "\\b")
                      .matcher(scene)
                      .find();
                })
            .toList();
    if (!shown.isEmpty()) return " People: " + String.join("; ", shown) + ".";
    final List<String> all = cast.stream().filter(entry -> entry.contains(":")).toList();
    return all.isEmpty() || !SOMEBODY.matcher(scene).find()
        ? ""
        : " People: " + String.join("; ", all) + ".";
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
    return parse(answer, count, List.of());
  }

  /** As {@link #parse(String, int)}, with how the people look added to the pictures of them. */
  static List<String> parse(final String answer, final int count, final List<String> cast) {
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
        scenes.getLast().append(' ').append(detail);
      }
    }
    final String suffix = (style.isEmpty() ? "" : " Style: " + style + ".") + NO_WORDS;
    final List<String> found = new ArrayList<>();
    for (int i = 0; i < scenes.size() && found.size() < count; i++) {
      // A short numbered line with nothing under it was the description after all.
      final String detail = scenes.get(i).toString().strip();
      final String text = detail.isEmpty() ? headings.get(i) : detail;
      if (!text.isEmpty()) {
        final String shown = cut(text);
        found.add(painted(shown, cast) + suffix);
      }
    }
    return found;
  }

  /** The first {@link #WORDS_MAX} words. */
  private static String cut(final String text) {
    final String[] all = text.split("\\s+");
    return String.join(" ", java.util.Arrays.copyOf(all, Math.min(all.length, WORDS_MAX)));
  }

  /** A JSON schema for an object whose properties are all required. */
  private static Map<String, Object> object(final Map<String, Object> properties) {
    return Map.of(
        "type", "object", "properties", properties, "required", new TreeSet<>(properties.keySet()));
  }

  /** A JSON schema for a list. */
  private static Map<String, Object> array(final Map<String, Object> items) {
    return Map.of("type", "array", "items", items);
  }
}
