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

import java.util.List;
import java.util.Map;
import net.blantz.cloudchat.CloudChatRequest;

/**
 * One question to the scenes model, asked through the router's Anthropic Messages route with the
 * answer's shape given. (Lyrics are not asked this way: {@link OllamaChat}.)
 */
final class Question {

  private Question() {}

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
