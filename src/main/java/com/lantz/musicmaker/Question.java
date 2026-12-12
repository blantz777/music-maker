package com.lantz.musicmaker;

import com.lantz.cloudchat.CloudChatRequest;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * One question to the lyrics model, asked through the router's chat route. That route is built for
 * conversations: it leaves out a client's system message, and it keeps every request without a
 * session id from one caller in a single conversation for the hour, so an earlier song's lyrics or
 * slideshow plan would shape the next answer. So the rules are sent at the top of the question
 * itself (and as the system message, for an endpoint that does read it), and every question says it
 * is a conversation of its own.
 */
final class Question {

  private Question() {}

  /**
   * A question in a conversation of its own.
   *
   * @param model the model or router route
   * @param rules what the model is told about the job
   * @param question this question
   * @param maxTokens the longest answer
   * @return the request
   */
  static CloudChatRequest of(
      final String model, final String rules, final String question, final int maxTokens) {
    return of(model, rules, question, maxTokens, UUID.randomUUID().toString());
  }

  /** As {@link #of(String, String, String, int)}, in the conversation with this id. */
  static CloudChatRequest of(
      final String model,
      final String rules,
      final String question,
      final int maxTokens,
      final String conversation) {
    return CloudChatRequest.of(model, rules, List.of(), rules + "\n" + question)
        .withMaxTokens(maxTokens)
        // The router reads an Anthropic request's session from metadata.user_id.
        .withExtra("metadata", Map.of("user_id", "music-maker-" + conversation));
  }

  /**
   * A question whose answer is JSON of a given shape. The router answers these on its
   * structured-output path: one call to the model with the rules as its system message, held to the
   * shape, without the chat route's memory, knowledge base or web tools.
   *
   * @param model the model or router route
   * @param rules what the model is told about the job
   * @param question this question
   * @param maxTokens the longest answer
   * @param schema the JSON schema of the answer
   * @return the request
   */
  static CloudChatRequest shaped(
      final String model,
      final String rules,
      final String question,
      final int maxTokens,
      final Map<String, Object> schema) {
    return CloudChatRequest.of(model, rules, List.of(), question)
        .withMaxTokens(maxTokens)
        .withExtra(
            "output_config", Map.of("format", Map.of("type", "json_schema", "schema", schema)));
  }
}
