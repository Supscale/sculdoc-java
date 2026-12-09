package com.sculdoc.client;

import java.util.List;

/** 409: conflict with the current state, e.g. an idempotency key reused with another request ({@code idempotency.mismatch}). */
public class ConflictException extends SculdocApiException {
	private static final long serialVersionUID = 1L;

	/**
	 * Creates the error of an answer of the API.
	 *
	 * @param status HTTP status
	 * @param code stable machine code, e.g. {@code data.invalid}
	 * @param message English message, for logs
	 * @param issues validation issues, with their JSON paths
	 * @param requestId id of the request, to quote to support
	 */
	public ConflictException(int status, String code, String message, List<Issue> issues, String requestId) {
		super(status, code, message, issues, requestId);
	}
}
