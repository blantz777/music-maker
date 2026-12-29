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

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import net.blantz.appcommons.DemoMark;
import net.blantz.appcommons.HomeNetwork;
import net.blantz.appcommons.Makers;
import net.blantz.appcommons.ProofOfWork;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Stops a request that may not change or make anything before its body is read. An upload is up to
 * hundreds of megabytes, and Spring writes all of it to disk before a controller sees the request;
 * a filter runs first, so a visitor without a key, one past their share, or an upload for which
 * there is no room costs a refusal and nothing else.
 */
@Component
public class WriteGuard extends OncePerRequestFilter {

  /** Said when too many uploads already wait on disk for their slideshows. */
  static final String NO_ROOM =
      "Too many uploads are waiting just now. Please try again in a few minutes.";

  /** How the address of another take of a kept song ends: a song is started there too. */
  private static final String TAKES = "/takes";

  private static final Set<String> READS = Set.of("GET", "HEAD", "OPTIONS");

  /** Said when a request that is not an upload is larger than any the page sends. */
  static final String TOO_LARGE = "That is more than can be sent here.";

  /** Said when such a request doesn't say how large it is. */
  static final String NO_LENGTH = "The request must say how long it is.";

  /** The largest body of a request that is not an upload, unless the setting says otherwise. */
  static final long MAX_BODY_BYTES = 64 * 1024;

  private final FairShare gate;
  private final ShowJobs shows;
  private final ShowStore store;
  private final Limits limits;
  private final long maxBodyBytes;
  private final ObjectMapper mapper = new ObjectMapper();

  /**
   * Creates the guard.
   *
   * @param gate decides who may
   * @param shows knows how many slideshows are in the making
   * @param store knows how much uploaded material waits on disk
   * @param limits how much may
   */
  @Autowired
  public WriteGuard(
      final FairShare gate,
      final ShowJobs shows,
      final ShowStore store,
      final Limits limits,
      @Value("${music-maker.max-body-bytes:65536}") final long maxBodyBytes) {
    super();
    this.maxBodyBytes = maxBodyBytes;
    this.gate = gate;
    this.shows = shows;
    this.store = store;
    this.limits = limits;
  }

  /** As above, with the usual limit on a request that is not an upload. */
  WriteGuard(
      final FairShare gate, final ShowJobs shows, final ShowStore store, final Limits limits) {
    super();
    this.maxBodyBytes = MAX_BODY_BYTES;
    this.gate = gate;
    this.shows = shows;
    this.store = store;
    this.limits = limits;
  }

  @Override
  protected boolean shouldNotFilter(final HttpServletRequest request) {
    return READS.contains(request.getMethod()) || !request.getRequestURI().contains("/api/");
  }

  @Override
  protected void doFilterInternal(
      final HttpServletRequest request, final HttpServletResponse response, final FilterChain chain)
      throws ServletException, IOException {
    final Makers.Visitor visitor = Makers.Visitor.of(request);
    final String refused = gate.entry(visitor, HomeNetwork.address(request));
    if (refused != null) {
      final boolean keyless = FairShare.NO_KEY.equals(refused);
      refuse(response, keyless ? HttpStatus.BAD_REQUEST : HttpStatus.TOO_MANY_REQUESTS, refused);
      return;
    }
    // Answers, a new name, a gift's note, a report: a few hundred bytes of JSON. Only a slideshow's
    // upload is large, and its text fields are held to the same size by Tomcat
    // (server.tomcat.max-http-form-post-size). Refused here, before a byte of the body is read.
    final HttpStatus oversized = oversized(request);
    if (oversized != null) {
      final boolean large = oversized == HttpStatus.CONTENT_TOO_LARGE;
      refuse(response, oversized, large ? TOO_LARGE : NO_LENGTH);
      return;
    }
    // Making anything is a POST; renaming and deleting one's own are not, and neither is a report,
    // which anyone may send from wherever they see the page.
    final String uri = request.getRequestURI();
    final boolean making = "POST".equals(request.getMethod()) && !uri.endsWith("/report");
    final boolean outside = HomeNetwork.proxied(request);
    final String way = making ? gate.way(outside, DemoMark.marked(request)) : null;
    if (way != null) {
      refuse(response, HttpStatus.FORBIDDEN, way);
      return;
    }
    final String upload = upload(request);
    if (upload != null) {
      refuse(response, HttpStatus.TOO_MANY_REQUESTS, upload);
      return;
    }
    // Last, so that a request refused for another reason doesn't use up the page's work.
    final String proved =
        making && (uri.endsWith("/api/songs") || uri.endsWith("/api/shows") || uri.endsWith(TAKES))
            ? gate.proved(outside, request.getHeader(ProofOfWork.HEADER))
            : null;
    if (proved != null) {
      refuse(response, HttpStatus.FORBIDDEN, proved);
      return;
    }
    chain.doFilter(request, response);
  }

  /**
   * 413 for a body that is not an upload and is larger than the limit, 411 for one that comes in
   * pieces without saying how large it is (no browser sends JSON that way), else {@code null}.
   */
  private @Nullable HttpStatus oversized(final HttpServletRequest request) {
    final String type = request.getContentType();
    if (type != null && type.toLowerCase(java.util.Locale.ROOT).startsWith("multipart/")) {
      return null;
    }
    if (request.getContentLengthLong() > maxBodyBytes) return HttpStatus.CONTENT_TOO_LARGE;
    final boolean pieces =
        request.getContentLengthLong() < 0 && request.getHeader("Transfer-Encoding") != null;
    return pieces ? HttpStatus.LENGTH_REQUIRED : null;
  }

  /** Why a new slideshow's upload isn't taken, or {@code null}; nothing else uploads. */
  private @Nullable String upload(final HttpServletRequest request) {
    if (!request.getRequestURI().endsWith("/api/shows")) return null;
    if (store.waitingBytes() >= limits.maxUploadBytesWaiting()) return NO_ROOM;
    return gate.busy(shows.unfinished());
  }

  private void refuse(
      final HttpServletResponse response, final HttpStatus status, final String sentence)
      throws IOException {
    response.setStatus(status.value());
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
    response.getWriter().write(mapper.writeValueAsString(Map.of("error", sentence)));
  }
}
