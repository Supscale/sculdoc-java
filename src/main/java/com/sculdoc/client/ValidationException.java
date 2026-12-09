package com.sculdoc.client;

import java.util.List;

/**
 * 422: data refused by the contract of the version ({@code data.invalid}, one {@link #issues() issue} per JSON path),
 * unpinned version refused ({@code version.unpinned}), document over a limit of its template ({@code render.limits}).
 */
public class ValidationException extends SculdocApiException {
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
	public ValidationException(int status, String code, String message, List<Issue> issues, String requestId) {
		super(status, code, message, issues, requestId);
	}
}
