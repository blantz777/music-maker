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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import net.blantz.cloudchat.CloudChatProvider;
import net.blantz.cloudchat.CloudChatRequest;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ScenePlannerTest {

  private static final String ANSWER =
      """
      **Style:** soft watercolor, warm palette
      1. A red kayak on a calm lake at sunrise.
      2) "A beagle asleep on a porch swing"
      - Mood: sleepy
      Some stray note
      3 - A pizza smoking in an oven
      """;

  private final CloudChatProvider provider = mock(CloudChatProvider.class);
  private final ScenePlanner planner =
      new ScenePlanner(Songs.props("http://l", "http://m", "x"), provider);

  @Test
  void eachSceneGetsTheSharedStyleAndNoWords() {
    assertThat(ScenePlanner.parse(ANSWER, 5))
        .containsExactly(
            "A red kayak on a calm lake at sunrise. Style: soft watercolor, warm palette."
                + ScenePlanner.NO_WORDS,
            "A beagle asleep on a porch swing Style: soft watercolor, warm palette."
                + ScenePlanner.NO_WORDS,
            "A pizza smoking in an oven Style: soft watercolor, warm palette."
                + ScenePlanner.NO_WORDS);
  }

  @Test
  void scenesPastTheCountAreDroppedAndAMissingStyleIsLeftOut() {
    assertThat(ScenePlanner.parse(ANSWER, 2)).hasSize(2);
    assertThat(ScenePlanner.parse("1. A lake\n2. A hill", 2))
        .containsExactly("A lake" + ScenePlanner.NO_WORDS, "A hill" + ScenePlanner.NO_WORDS);
    assertThat(ScenePlanner.parse("no list here", 3)).isEmpty();
  }

  @Test
  void aBriefPerPictureIsReadFromTheLinesUnderItsHeading() {
    final String briefs =
        """
        **Picture\u202f1 \u2013 \u201cCorn\u2011field Dawn\u201d**
        *Prompt for an image generator*

        - **Setting:** Rows of tall corn under a pastel sunrise.
        - **Lighting:** Warm golden light.
        \u2022 A lone scarecrow

        ---

        Scene 2
        Main subjects: A small red kayak near the bank.

        Image 3:
        4. one two three four five
        too short to be a scene, so this is its detail
        5. one two three four five six
        ignored
        """;
    assertThat(ScenePlanner.parse(briefs, 9))
        .containsExactly(
            "Prompt for an image generator Rows of tall corn under a pastel sunrise. Warm golden"
                + " light. A lone scarecrow"
                + ScenePlanner.NO_WORDS,
            "A small red kayak near the bank." + ScenePlanner.NO_WORDS,
            "too short to be a scene, so this is its detail" + ScenePlanner.NO_WORDS,
            "one two three four five six" + ScenePlanner.NO_WORDS);
    // Empty scenes don't count toward the number wanted.
    assertThat(ScenePlanner.parse(briefs, 3)).hasSize(3).last().asString().startsWith("too short");
  }

  @Test
  void aLongDescriptionIsCutToSixtyWords() {
    final String sixty = "w ".repeat(ScenePlanner.WORDS_MAX).strip();
    assertThat(ScenePlanner.parse("1. " + sixty, 1)).containsExactly(sixty + ScenePlanner.NO_WORDS);
    assertThat(ScenePlanner.parse("1. " + sixty + " extra", 1))
        .containsExactly(sixty + ScenePlanner.NO_WORDS);
    assertThat(ScenePlanner.parse("1.\n" + sixty + "\nmore", 1))
        .containsExactly(sixty + ScenePlanner.NO_WORDS);
  }

  @Test
  void theModelIsToldTheTitleTheCountAndWhatItIsAbout() {
    when(provider.answer(any())).thenReturn(ANSWER);
    assertThat(planner.plan("Dana's Day", "she loves kayaking", "", 3)).hasSize(3);
    final ArgumentCaptor<CloudChatRequest> sent = ArgumentCaptor.forClass(CloudChatRequest.class);
    verify(provider).answer(sent.capture());
    assertThat(sent.getValue())
        .isEqualTo(
            Question.shaped(
                "brainiac",
                ScenePlanner.SYSTEM,
                "Title: Dana's Day\nPictures wanted: 3\n\nWhat it is about:\nshe loves kayaking",
                100,
                ScenePlanner.PLAN_SCHEMA));
    assertThat(sent.getValue().system()).isEqualTo(ScenePlanner.SYSTEM);
    assertThat(sent.getValue().maxTokens()).isEqualTo(100);
    assertThat(sent.getValue().extraFields())
        .isEqualTo(
            Map.of(
                "output_config",
                Map.of(
                    "format", Map.of("type", "json_schema", "schema", ScenePlanner.PLAN_SCHEMA))));
    assertThat(ScenePlanner.PLAN_SCHEMA.toString())
        .contains("required=[pictures, style]")
        .contains("required=[scene, time]")
        .contains("type=array")
        .contains("type=object")
        .contains("time={type=integer}")
        .contains("scene={type=string}");
    assertThat(ScenePlanner.CAST_SCHEMA.toString())
        .contains("required=[times]")
        .contains("required=[people, when]")
        .contains("required=[looks, name]");
  }

  @Test
  void whatThePicturesShouldBringOutFollowsWhatTheAudioIsAbout() {
    when(provider.answer(any())).thenReturn("{\"times\":[]}", "1. A lake");
    planner.plan("T", "the words", "paper cut-outs", 1);
    final ArgumentCaptor<CloudChatRequest> sent = ArgumentCaptor.forClass(CloudChatRequest.class);
    verify(provider, times(2)).answer(sent.capture());
    assertThat(sent.getValue().userPrompt())
        .endsWith(
            "What it is about:\nthe words\n\nWhat the pictures should bring out:\npaper cut-outs");
  }

  @Test
  void namesFromTheWordsAndNumbersAreTakenOutOfThePictures() {
    final String words =
        "We met in a neighborhood bar, Wendy You laughed\nVegas lights and a promise\n"
            + "Oh Dana; Biscuit sings along, said Mary-Lou and O'Brien";
    assertThat(ScenePlanner.names(words)).containsExactly("Biscuit", "Dana", "Mary", "Wendy");
    assertThat(ScenePlanner.names("no names here. Just words\nAnd Lines")).containsExactly("Lines");
    when(provider.answer(any()))
        .thenReturn(
            "Style: warm film\n1. Wendy enters a bar, 27 years ago, Wendy's smile and Wendys hat."
                + "\n2. The 3rd of 2,000 lights over Dana, in 1999.");
    assertThat(planner.plan("T", words, "", 2))
        .containsExactly(
            "the person enters a bar, years ago, the person's smile and Wendys hat."
                + " Style: warm film."
                + ScenePlanner.NO_WORDS,
            "The of lights over the person, in ." + " Style: warm film." + ScenePlanner.NO_WORDS);
    assertThat(ScenePlanner.scrub("A dog. And 7 cats", java.util.Set.of()))
        .isEqualTo("A dog. And cats");
  }

  private static String person(final String name, final String looks) {
    return "{\"name\":\"" + name + "\",\"looks\":\"" + looks + "\"}";
  }

  private static String time(final String when, final String... people) {
    return "{\"when\":\"" + when + "\",\"people\":[" + String.join(",", people) + "]}";
  }

  private static String cast(final String... times) {
    return "{\"times\":[" + String.join(",", times) + "]}";
  }

  private static String picture(final int time, final String scene) {
    return "{\"time\":" + time + ",\"scene\":\"" + scene + "\"}";
  }

  private static String plan(final String style, final String... pictures) {
    return "```json\n{\"style\":\""
        + style
        + "\",\"pictures\":["
        + String.join(",", pictures)
        + "]}\n```";
  }

  @Test
  void thePeopleAreListedOnceAndTheirLooksGoWithEveryPictureThatShowsThem() {
    final String woman = "the woman: in her early fifties, short blond hair";
    final String man = "the man: gray hair, a short beard";
    when(provider.answer(any()))
        .thenReturn(
            cast(
                time(
                    " now ",
                    person(
                        " the woman ", "in her early 50s, short blond hair, build not specified"),
                    person("the: man", " gray hair,, a short beard , skin tone unspecified"),
                    person("the dog", "not given"),
                    person("", "spotted"))),
            plan(
                "warm film.",
                picture(1, "The Woman laughs in a bar."),
                picture(1, "A red kayak on a lake."),
                picture(1, " The man and the woman walk a trail "),
                picture(1, ""),
                picture(1, "Their dog on a porch"),
                picture(1, "One too many")));
    final String end = " Style: warm film." + ScenePlanner.NO_WORDS;
    assertThat(planner.plan("T", "the words", "She is 52, blond. He has a beard", 4))
        .containsExactly(
            "The Woman laughs in a bar. People: in her early fifties, short blond hair."
                    .replace("People: ", "People: the woman: ")
                + end,
            "A red kayak on a lake." + end,
            "The man and the woman walk a trail People: "
                + woman
                + "; "
                + man.replace("the man", "the  man")
                + "."
                + end,
            "Their dog on a porch People: "
                + woman
                + "; "
                + man.replace("the man", "the  man")
                + "."
                + end);
    final ArgumentCaptor<CloudChatRequest> sent = ArgumentCaptor.forClass(CloudChatRequest.class);
    verify(provider, times(2)).answer(sent.capture());
    assertThat(sent.getAllValues().get(0))
        .isEqualTo(
            Question.shaped(
                "brainiac",
                ScenePlanner.CAST_SYSTEM,
                "The description:\nShe is fifty-two, blond. He has a beard"
                    + ScenePlanner.WORDS
                    + "the words",
                100,
                ScenePlanner.CAST_SCHEMA));
    assertThat(sent.getAllValues().get(1).userPrompt())
        .endsWith(
            "She is 52, blond. He has a beard"
                + ScenePlanner.TIMES
                + "\nTime 1, now: the woman, the  man, the dog");
  }

  @Test
  void peopleLookAsTheyDidAtThePicturesTime() {
    final String then =
        time("27 years ago", person("the woman", "in her late thirties"), person("the son", ""));
    final String now =
        time(
            "now",
            person("the woman", "in her mid sixties, graying"),
            person("the grandson", "mid‑twenties"));
    when(provider.answer(any()))
        .thenReturn(
            cast(then, now, time("never")),
            plan(
                "",
                picture(1, "The woman and the son at a bar"),
                picture(2, "The woman and the grandson on a porch"),
                picture(0, "The woman by a lake"),
                picture(3, "The woman by a fire"),
                picture(2, "The son alone"),
                picture(1, "A corn‑field")));
    assertThat(planner.plan("T", "w".repeat(ScenePlanner.CAST_WORDS_MAX + 1), "She was 38", 9))
        .containsExactly(
            "The woman and the son at a bar People: the woman: in her late thirties."
                + ScenePlanner.NO_WORDS,
            "The woman and the young man on a porch People: the woman: in her mid sixties, graying;"
                + " the young man: mid-twenties."
                + ScenePlanner.NO_WORDS,
            "The woman by a lake People: the woman: in her late thirties." + ScenePlanner.NO_WORDS,
            "The woman by a fire People: the woman: in her mid sixties, graying."
                + ScenePlanner.NO_WORDS,
            "The son alone People: the woman: in her mid sixties, graying; the young man:"
                + " mid-twenties."
                + ScenePlanner.NO_WORDS,
            "A corn-field" + ScenePlanner.NO_WORDS);
    final ArgumentCaptor<CloudChatRequest> sent = ArgumentCaptor.forClass(CloudChatRequest.class);
    verify(provider, times(2)).answer(sent.capture());
    assertThat(sent.getAllValues().get(0).userPrompt())
        .endsWith(ScenePlanner.WORDS + "w".repeat(ScenePlanner.CAST_WORDS_MAX));
    assertThat(sent.getAllValues().get(1).userPrompt())
        .endsWith(
            ScenePlanner.TIMES
                + "\nTime 1, 27 years ago: the woman, the son"
                + "\nTime 2, now: the woman, the grandson");
  }

  @Test
  void aLaterTimeThatGivesOnlyTheAgeKeepsTheRestOfThePersonsLooks() {
    when(provider.answer(any()))
        .thenReturn(
            cast(
                time(
                    "then",
                    person("the man", "about forty, brown hair, tall"),
                    person("the aunt", "red hair"),
                    person("the son", "")),
                time(
                    "now",
                    person("the man", "about seventy"),
                    person("the aunt", ""),
                    person("the son", "in his forties"),
                    person("the woman", "in her sixties, gray hair")),
                time(
                    "later",
                    person("the man", "ninety"),
                    person("the woman", "ninety, white hair"),
                    person("the son", ""),
                    person("", "tall, thin")),
                time("last", person("the man", ""), person("the woman", "frail"))));
    assertThat(planner.cast("x", "y"))
        .containsExactly(
            new ScenePlanner.Time(
                "then",
                List.of("the man: about forty, brown hair, tall", "the aunt: red hair", "the son")),
            new ScenePlanner.Time(
                "now",
                List.of(
                    "the man: about seventy, brown hair, tall",
                    "the aunt",
                    "the son: in his forties",
                    "the woman: in her sixties, gray hair")),
            new ScenePlanner.Time(
                "later",
                List.of(
                    "the man: ninety, brown hair, tall",
                    "the woman: ninety, white hair",
                    "the son")),
            // Nothing said of someone this time is nothing, not what was kept of them.
            new ScenePlanner.Time("last", List.of("the man", "the woman: frail, white hair")));
    when(provider.answer(any()))
        .thenReturn(cast(time("now", person("the man", ""), person("", "tall, thin"))));
    assertThat(planner.cast("x", "y")).isEmpty();
  }

  @Test
  void aSonOrGranddaughterOfTwentyOrMoreIsCalledByTheirAge() {
    final List<String> people =
        List.of(
            "the grandson: in his mid twenties",
            "the Daughter: about forty, red hair",
            "the son: in his sixties",
            "the niece: thirty",
            "the nephew: fifty",
            "the granddaughter: in her nineties",
            "the boy: about twelve years old",
            "the girl",
            "the son in law: thirty",
            "the man: sixty");
    final String all =
        "The grandson, the daughter, the Son, the niece, the nephew, the granddaughter, the boy,"
            + " the girl, the son in law, the man and grandsons";
    assertThat(
            ScenePlanner.scenes(
                "1. " + all, 1, List.of(new ScenePlanner.Time("now", people)), List.of()))
        .containsExactly(
            "The young man, the middle-aged woman, the older man, the young woman, the middle-aged"
                + " man, the older woman, the boy, the girl, the older man in law, the man and"
                + " grandsons People: the young man: in his mid twenties; the middle-aged woman:"
                + " about forty, red hair; the older man: in his sixties; the young woman: thirty;"
                + " the middle-aged man: fifty; the older woman: in her nineties; the boy: about"
                + " twelve years old; the older man in law: thirty; the man: sixty."
                + ScenePlanner.NO_WORDS);
  }

  @Test
  void aPictureWithoutATimeTakesItFromItsPlaceInTheShow() {
    final List<ScenePlanner.Time> times =
        List.of(
            new ScenePlanner.Time("then", List.of("the man: young")),
            new ScenePlanner.Time("now", List.of("the man: old")));
    assertThat(
            ScenePlanner.scenes(
                plan(
                    "",
                    picture(0, "A man"),
                    picture(9, "A man"),
                    picture(-1, "A man"),
                    picture(1, "A man"),
                    picture(2, "A man"),
                    picture(1, "A man")),
                6,
                times,
                List.of()))
        .containsExactly(
            "A man People: the man: young." + ScenePlanner.NO_WORDS,
            "A man People: the man: young." + ScenePlanner.NO_WORDS,
            "A man People: the man: young." + ScenePlanner.NO_WORDS,
            "A man People: the man: young." + ScenePlanner.NO_WORDS,
            "A man People: the man: old." + ScenePlanner.NO_WORDS,
            "A man People: the man: young." + ScenePlanner.NO_WORDS);
    assertThat(
            ScenePlanner.scenes(
                plan("", picture(2, "A man"), picture(0, "A man"), picture(0, "A man")),
                3,
                times,
                List.of()))
        .containsExactly(
            "A man People: the man: old." + ScenePlanner.NO_WORDS,
            "A man People: the man: young." + ScenePlanner.NO_WORDS,
            "A man People: the man: old." + ScenePlanner.NO_WORDS);
    assertThat(ScenePlanner.scenes("Style: x\n1. The man", 3, times, List.of()))
        .containsExactly("The man People: the man: old. Style: x." + ScenePlanner.NO_WORDS);
    assertThat(ScenePlanner.scenes("} not json {", 3, times, List.of())).isEmpty();
    assertThat(ScenePlanner.scenes("{ not json }", 3, times, List.of())).isEmpty();
    assertThat(ScenePlanner.scenes("{\"pictures\":[]}\n1. A man", 3, List.of(), List.of("x: y")))
        .containsExactly("A man People: x: y." + ScenePlanner.NO_WORDS);
  }

  @Test
  void aDescriptionWithoutPeopleOrNoDescriptionAddsNoLooks() {
    when(provider.answer(any())).thenReturn(cast(), "1. A man on a hill");
    assertThat(planner.plan("T", "the words", "paper cut-outs", 1))
        .containsExactly("A man on a hill" + ScenePlanner.NO_WORDS);
    assertThat(ScenePlanner.parse("1. A man on a hill", 1))
        .containsExactly("A man on a hill" + ScenePlanner.NO_WORDS);
    when(provider.answer(any()))
        .thenReturn(cast(time("now", person("the man", "unknown"))), "1. A man on a hill");
    assertThat(planner.plan("T", "the words", "paper cut-outs", 1))
        .containsExactly("A man on a hill" + ScenePlanner.NO_WORDS);
  }

  @Test
  void whenNobodyIsListedThePeopleAreAskedForAgainAndThenTheDescriptionItselfIsUsed() {
    when(provider.answer(any()))
        .thenReturn(
            "none",
            cast(time("now", person("the woman", "short blond hair"))),
            "1. The woman at a bar\n2. A lake");
    assertThat(planner.plan("T", "the words", "She has short blond hair", 2))
        .containsExactly(
            "The woman at a bar People: the woman: short blond hair." + ScenePlanner.NO_WORDS,
            "A lake" + ScenePlanner.NO_WORDS);
    when(provider.answer(any()))
        .thenReturn(cast(), "", plan("", picture(1, "A woman at a bar"), picture(1, "A lake")));
    assertThat(planner.plan("T", "the words", "His wife Dana is 52 and blond. \n", 2))
        .containsExactly(
            "A woman at a bar People: as asked: His wife the person is fifty-two and blond."
                + ScenePlanner.NO_WORDS,
            "A lake" + ScenePlanner.NO_WORDS);
    final String asked = "A woman, blond. " + "x".repeat(400);
    when(provider.answer(any())).thenReturn("none", "none", "1. A man");
    assertThat(planner.plan("T", "the words", asked, 1))
        .containsExactly(
            "A man People: as asked: " + asked.substring(0, 400) + "." + ScenePlanner.NO_WORDS);
  }

  @Test
  void numbersUnderAHundredAreSpelledOut() {
    assertThat(
            ScenePlanner.spelled(
                "0, 7, 12, 19, 20, 21, 55, 90, 99; 100 and 1999 stay, a1 too; 20s 30's 90s 10s"))
        .isEqualTo(
            "zero, seven, twelve, nineteen, twenty, twenty-one, fifty-five, ninety, ninety-nine;"
                + " 100 and 1999 stay, a1 too; twenties thirties nineties 10s");
  }

  @Test
  void veryLongTextIsCutAndNoScenesIsAnError() {
    when(provider.answer(any())).thenReturn("1. A lake");
    planner.plan("T", "a".repeat(ScenePlanner.ABOUT_MAX), "", 1);
    planner.plan("T", "b".repeat(ScenePlanner.ABOUT_MAX + 1), "", 1);
    final ArgumentCaptor<CloudChatRequest> sent = ArgumentCaptor.forClass(CloudChatRequest.class);
    verify(provider, org.mockito.Mockito.times(2)).answer(sent.capture());
    assertThat(sent.getAllValues().get(0).toString()).contains("a".repeat(ScenePlanner.ABOUT_MAX));
    assertThat(sent.getAllValues().get(1).toString())
        .contains("b".repeat(ScenePlanner.ABOUT_MAX))
        .doesNotContain("b".repeat(ScenePlanner.ABOUT_MAX + 1));
    when(provider.answer(any())).thenReturn("Sorry, I can't.");
    assertThatThrownBy(() -> planner.plan("T", "x", "", 2))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("scenes: the model described none");
  }

  @Test
  void theRealPlannerIsBuiltFromTheSettings() {
    assertThat(new ScenePlanner(Songs.props("http://l", "http://m", "x"), new ObjectMapper()))
        .isNotNull();
  }
}
