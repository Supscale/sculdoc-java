package com.sculdoc.client;

import com.sculdoc.client.generated.model.Render;
import java.util.List;

/**
 * 410: archived version ({@code version.archived}), document deleted by the retention policy
 * ({@code document.expired}), or not kept as its caller asked ({@code document.not_retained}, with its
 * {@link #render()}).
 */
public class GoneException extends SculdocApiException {
	private static final long serialVersionUID = 1L;
	private final transient Render render;

	/**
	 * Creates the error of an answer of the API.
	 *
	 * @param status HTTP status
	 * @param code stable machine code, e.g. {@code data.invalid}
	 * @param message English message, for logs
	 * @param issues validation issues, with their JSON paths
	 * @param requestId id of the request, to quote to support
	 */
	public GoneException(int status, String code, String message, List<Issue> issues, String requestId) {
		this(status, code, message, issues, requestId, null);
	}

	/**
	 * Creates the error of an answer of the API that carries a render ({@code document.not_retained}).
	 *
	 * @param status HTTP status
	 * @param code stable machine code, e.g. {@code document.not_retained}
	 * @param message English message, for logs
	 * @param issues validation issues, with their JSON paths
	 * @param requestId id of the request, to quote to support
	 * @param render the render beside the error, or null
	 */
	public GoneException(
			int status, String code, String message, List<Issue> issues, String requestId, Render render) {
		super(status, code, message, issues, requestId);
		this.render = render;
	}

	/**
	 * {@code document.not_retained}: the render, with its manifest and the SHA-256 of the PDF.
	 *
	 * @return the render, or null for the other codes
	 */
	public Render render() {
		return render;
	}
}
