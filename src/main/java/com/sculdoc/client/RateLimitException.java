package com.sculdoc.client;

import java.util.List;

/** 429: rate limit of the key or quota of the organization; {@link #retryAfter()} seconds before a retry may succeed. */
public class RateLimitException extends SculdocApiException {
	private static final long serialVersionUID = 1L;
	private final Integer retryAfter;

	/**
	 * Creates the error of a 429 answer.
	 *
	 * @param status HTTP status (429)
	 * @param code stable machine code, e.g. {@code quota.key_renders_per_minute}
	 * @param message English message, for logs
	 * @param issues validation issues (none for this status)
	 * @param requestId id of the request, to quote to support
	 * @param retryAfter seconds before the same request may succeed, or null
	 */
	public RateLimitException(
			int status, String code, String message, List<Issue> issues, String requestId, Integer retryAfter) {
		super(status, code, message, issues, requestId);
		this.retryAfter = retryAfter;
	}

	/**
	 * Seconds before the same request may succeed ({@code error.retryAfter} or the {@code Retry-After} header).
	 *
	 * @return the delay in seconds, or null when the API gave none
	 */
	public Integer retryAfter() {
		return retryAfter;
	}
}
