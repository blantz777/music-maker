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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Duration;
import java.util.Map;
import net.blantz.cloudchat.CloudChatProvider;
import net.blantz.cloudchat.CloudChatRequest;
import net.blantz.cloudchat.CloudChatResponse;
import net.blantz.cloudchat.CloudHttp;

/**
 * Asks a model of the cluster directly, through the router's gateway to a node's Ollama ({@code
 * /ollama/<node>/api/chat}): the model alone, in the node's line with the chats.
 *
 * <p>The router's chat routes are not used for lyrics. They run a keyword step before any model
 * that answers with a tool when the prompt reads like a request for one, and a song's answers are
 * whatever a maker typed: "make", "draw" or "create" beside "picture", "photo" or "portrait" reads
 * like a request to paint, and the reply would be a picture's address, not lyrics. The gateway runs
 * no such step, keeps no conversation and reads the system message.
 */
final class OllamaChat implements CloudChatProvider {

  /** This provider's name, the prefix of its error messages. */
  static final String NAME = "Lyrics API";

  private final String gatewayUrl;
  private final int numCtx;
  private final String think;
  private final Duration timeout;
  private final CloudHttp http;

  /**
   * @param gatewayUrl the router's gateway to the node ({@code .../ollama/ultra128})
   * @param numCtx the model's context window, which must be the one every other client of that
   *     model sends, or Ollama loads the model anew
   * @param think how much the model thinks before it answers: "true", "false", a level the model
   *     knows ("medium"), or blank for the model's own default
   * @param timeout how long one answer may take
   * @param http sends the request
   */
  OllamaChat(
      final String gatewayUrl,
      final int numCtx,
      final String think,
      final Duration timeout,
      final CloudHttp http) {
    this.gatewayUrl = gatewayUrl.replaceAll("/+$", "");
    this.numCtx = numCtx;
    this.think = think.strip();
    this.timeout = timeout;
    this.http = http;
  }

  @Override
  public String name() {
    return NAME;
  }

  @Override
  public CloudChatResponse send(final CloudChatRequest request) {
    final ObjectNode body = http.mapper().createObjectNode();
    body.put("model", request.model()).put("stream", false);
    final ArrayNode messages = body.putArray("messages");
    if (request.system() != null) {
      messages.addObject().put("role", "system").put("content", request.system());
    }
    messages.addObject().put("role", "user").put("content", request.userPrompt());
    if ("true".equals(think) || "false".equals(think)) {
      body.put("think", Boolean.parseBoolean(think));
    } else if (!think.isEmpty()) {
      body.put("think", think);
    }
    final ObjectNode options = body.putObject("options");
    options.put("num_ctx", numCtx);
    if (request.maxTokens() != null) options.put("num_predict", request.maxTokens());
    final JsonNode reply = http.postJson(NAME, gatewayUrl + "/api/chat", Map.of(), body, timeout);
    return new CloudChatResponse(
        reply.path("message").path("content").asText().strip(),
        reply.path("done_reason").asText("stop"));
  }
}
