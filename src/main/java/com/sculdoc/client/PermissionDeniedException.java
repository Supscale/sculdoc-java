package com.sculdoc.client;

import java.util.List;

/**
 * 403: the API key may not do this: access or folder scope of the key ({@code forbidden}), address outside its allowed
 * IP ranges ({@code api_key.ip_not_allowed}), feature outside the plan of the organization
 * ({@code plan.feature_required}).
 */
public class PermissionDeniedException extends SculdocApiException {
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
	public PermissionDeniedException(int status, String code, String message, List<Issue> issues, String requestId) {
		super(status, code, message, issues, requestId);
	}
}
