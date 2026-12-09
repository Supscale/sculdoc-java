package com.sculdoc.client;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sculdoc.client.generated.ApiClient;
import com.sculdoc.client.generated.ApiException;
import com.sculdoc.client.generated.model.Render;
import java.net.http.HttpHeaders;
import java.util.ArrayList;
import java.util.List;

/**
 * Any non-2xx answer of the API: the HTTP status, the stable machine code, the JSON paths of validation issues and the
 * request id to quote to the support. One subclass per status a caller handles differently.
 */
public class SculdocApiException extends SculdocException {
	private static final long serialVersionUID = 1L;
	private static final ObjectMapper MAPPER =
			new ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
	// the mapper of the generated models (dates, nullable fields), for the render of `document.not_retained`
	private static final ObjectMapper MODELS = ApiClient.createDefaultObjectMapper();

	private final int status;
	private final String code;
	private final transient List<Issue> issues;
	private final String requestId;

	/**
	 * Creates the error of an answer of the API.
	 *
	 * @param status HTTP status
	 * @param code stable machine code, e.g. {@code data.invalid}
	 * @param message English message, for logs
	 * @param issues validation issues, with their JSON paths
	 * @param requestId id of the request, to quote to support
	 */
	public SculdocApiException(int status, String code, String message, List<Issue> issues, String requestId) {
		super(message);
		this.status = status;
		this.code = code;
		this.issues = List.copyOf(issues);
		this.requestId = requestId;
	}

	/**
	 * HTTP status of the answer.
	 *
	 * @return the status
	 */
	public int status() {
		return status;
	}

	/**
	 * Stable machine code of the error, e.g. {@code data.invalid} ({@code http.<status>} when the answer was not
	 * the JSON error of the API). The catalogue of codes is in the API reference.
	 *
	 * @return the code
	 */
	public String code() {
		return code;
	}

	/**
	 * Validation issues, each with its JSON path; empty for most errors.
	 *
	 * @return the issues
	 */
	public List<Issue> issues() {
		return issues;
	}

	/**
	 * Id of the request, to quote to support.
	 *
	 * @return the id, or null when the answer did not come from the API
	 */
	public String requestId() {
		return requestId;
	}

	/**
	 * The typed error of an answer.
	 *
	 * @param status HTTP status
	 * @param headers headers of the answer, or null
	 * @param body raw body (the JSON error envelope of the API, if any)
	 * @return the subclass matching the status
	 */
	public static SculdocApiException of(int status, HttpHeaders headers, String body) {
		String code = "http." + status;
		String message = "HTTP " + status;
		String requestId = null;
		Integer retryAfter = null;
		List<Issue> issues = new ArrayList<>();
		Render render = null;
		try {
			JsonNode root = body == null || body.isBlank() ? null : MAPPER.readTree(body);
			JsonNode error = root == null ? null : root.get("error");
			if (error != null && error.hasNonNull("code") && error.hasNonNull("message")) {
				code = error.get("code").asText();
				message = error.get("message").asText();
				for (JsonNode i : error.path("issues"))
					issues.add(new Issue(i.path("path").asText(), i.path("message").asText()));
				if (error.hasNonNull("retryAfter")) retryAfter = error.get("retryAfter").asInt();
				if (root.hasNonNull("requestId")) requestId = root.get("requestId").asText();
				if (root.path("render").isObject()) render = render(root.get("render"));
			}
		} catch (Exception ignored) {
			// not the JSON envelope of the API (proxy, load balancer): status only
		}
		if (retryAfter == null && headers != null) {
			try {
				retryAfter = headers.firstValue("retry-after").map(Integer::valueOf).filter(s -> s > 0).orElse(null);
			} catch (NumberFormatException ignored) {
				// an HTTP date: not used by the API
			}
		}
		return switch (status) {
			case 400 -> new BadRequestException(status, code, message, issues, requestId);
			case 401 -> new AuthenticationException(status, code, message, issues, requestId);
			case 403 -> new PermissionDeniedException(status, code, message, issues, requestId);
			case 404 -> new NotFoundException(status, code, message, issues, requestId);
			case 409 -> new ConflictException(status, code, message, issues, requestId);
			case 410 -> new GoneException(status, code, message, issues, requestId, render);
			case 422 -> new ValidationException(status, code, message, issues, requestId);
			case 429 -> new RateLimitException(status, code, message, issues, requestId, retryAfter);
			default -> new SculdocApiException(status, code, message, issues, requestId);
		};
	}

	private static Render render(JsonNode node) {
		try {
			return MODELS.treeToValue(node, Render.class);
		} catch (Exception ignored) {
			return null; // not a render as the generated model reads it: the error keeps its code
		}
	}

	/**
	 * Converts an error of the generated layer ({@link SculdocClient#apiClient()}) into the typed error.
	 *
	 * @param e the error of the generated layer
	 * @return the typed error, or a {@link SculdocException} for a transport failure
	 */
	public static SculdocException of(ApiException e) {
		if (e.getCode() == 0) return new SculdocException(e.getMessage(), e);
		return of(e.getCode(), e.getResponseHeaders(), e.getResponseBody());
	}
}
