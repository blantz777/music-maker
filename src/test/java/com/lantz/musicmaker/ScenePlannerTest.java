package com.lantz.musicmaker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lantz.cloudchat.CloudChatProvider;
import com.lantz.cloudchat.CloudChatRequest;
import java.util.Map;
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
    final String question =
        "Title: Dana's Day\nPictures wanted: 3\n\nWhat it is about:\nshe loves kayaking"
            + ScenePlanner.FORMAT;
    final String conversation =
        ((Map<?, ?>) sent.getValue().extraFields().get("metadata"))
            .get("user_id")
            .toString()
            .substring("music-maker-".length());
    assertThat(conversation).hasSize(36);
    assertThat(sent.getValue())
        .isEqualTo(Question.of("brainiac", ScenePlanner.SYSTEM, question, 100, conversation));
    assertThat(sent.getValue().userPrompt()).isEqualTo(ScenePlanner.SYSTEM + "\n" + question);
    assertThat(sent.getValue().system()).isEqualTo(ScenePlanner.SYSTEM);
    assertThat(sent.getValue().maxTokens()).isEqualTo(100);
  }

  @Test
  void whatThePicturesShouldBringOutFollowsWhatTheAudioIsAbout() {
    when(provider.answer(any())).thenReturn("1. A lake");
    planner.plan("T", "the words", "paper cut-outs", 1);
    final ArgumentCaptor<CloudChatRequest> sent = ArgumentCaptor.forClass(CloudChatRequest.class);
    verify(provider, times(2)).answer(sent.capture());
    assertThat(sent.getValue().toString())
        .contains(
            "What it is about:\nthe words\n\nWhat the pictures should bring out:\npaper cut-outs"
                + ScenePlanner.FORMAT);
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

  @Test
  void thePeopleAreListedOnceAndTheirLooksGoWithEveryPictureThatShowsThem() {
    final String woman = "the woman: in her early fifties, short blond hair";
    final String man = "the man: gray hair, a short beard";
    when(provider.answer(any()))
        .thenReturn(
            "**People:** " + woman + " ;\n" + man + ".; ; the dog; : spotted",
            "Style: warm film\n1. The Woman laughs in a bar.\n2. A red kayak on a lake.\n"
                + "3. The man and the woman walk a trail\n4. Their dog on a porch");
    final String end = " Style: warm film." + ScenePlanner.NO_WORDS;
    assertThat(planner.plan("T", "the words", "She is 52, blond. He has a beard", 4))
        .containsExactly(
            "The Woman laughs in a bar. People: " + woman + "." + end,
            "A red kayak on a lake." + end,
            "The man and the woman walk a trail People: " + woman + "; " + man + "." + end,
            "Their dog on a porch People: " + woman + "; " + man + "." + end);
    final ArgumentCaptor<CloudChatRequest> sent = ArgumentCaptor.forClass(CloudChatRequest.class);
    verify(provider, times(2)).answer(sent.capture());
    assertThat(sent.getAllValues().get(0).toString())
        .contains(ScenePlanner.CAST_SYSTEM + "\nThe description:\nShe is fifty-two, blond. He has")
        .doesNotContain(sent.getAllValues().get(1).extraFields().get("metadata").toString());
    assertThat(sent.getAllValues().get(1).toString())
        .contains(
            "She is 52, blond. He has a beard\n\nThe people, by the only names to use for them:"
                + " the woman, the man. Name each one a picture shows; never write the couple,"
                + " the family or they."
                + ScenePlanner.FORMAT);
  }

  @Test
  void aDescriptionWithoutPeopleOrNoDescriptionAddsNoLooks() {
    when(provider.answer(any())).thenReturn("none", "1. A man on a hill");
    assertThat(planner.plan("T", "the words", "paper cut-outs", 1))
        .containsExactly("A man on a hill" + ScenePlanner.NO_WORDS);
    assertThat(ScenePlanner.parse("1. A man on a hill", 1))
        .containsExactly("A man on a hill" + ScenePlanner.NO_WORDS);
  }

  @Test
  void whenNobodyIsListedThePeopleAreAskedForAgainAndThenTheDescriptionItselfIsUsed() {
    when(provider.answer(any()))
        .thenReturn("none", "the woman: short blond hair", "1. The woman at a bar\n2. A lake");
    assertThat(planner.plan("T", "the words", "She has short blond hair", 2))
        .containsExactly(
            "The woman at a bar People: the woman: short blond hair." + ScenePlanner.NO_WORDS,
            "A lake" + ScenePlanner.NO_WORDS);
    when(provider.answer(any())).thenReturn("none", "", "1. A woman at a bar\n2. A lake");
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
    assertThat(ScenePlanner.spelled("0, 7, 12, 19, 20, 21, 55, 90, 99; 100 and 1999 stay, a1 too"))
        .isEqualTo(
            "zero, seven, twelve, nineteen, twenty, twenty-one, fifty-five, ninety, ninety-nine;"
                + " 100 and 1999 stay, a1 too");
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
