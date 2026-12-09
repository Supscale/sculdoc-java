package com.sculdoc.client;

import java.util.List;

/** 400: malformed request: body, query or parameters (code {@code bad_request}). */
public class BadRequestException extends SculdocApiException {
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
	public BadRequestException(int status, String code, String message, List<Issue> issues, String requestId) {
		super(status, code, message, issues, requestId);
	}
}
