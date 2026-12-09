package com.sculdoc.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sculdoc.client.generated.ApiClient;
import java.time.OffsetDateTime;
import java.util.Map;

/**
 * Envelope of a webhook delivery or of a job callback. Dedupe on {@code id}: a delivery may be retried.
 *
 * @param id id of the event: dedupe on it
 * @param type {@code job.completed}, {@code job.failed}, {@code job.lost}, {@code version.published},
 *     {@code version.deprecated}, {@code import.completed}, {@code import.failed}, {@code library.version.published}
 *     or {@code conformance.failed}; Sculdoc Sign: {@code envelope.sent}, {@code envelope.viewed},
 *     {@code recipient.signed}, {@code recipient.declined}, {@code envelope.completed}, {@code envelope.expired} or
 *     {@code envelope.canceled} (see {@link #isSignEvent()}); seal mandates: {@code seal_mandate.activated},
 *     {@code seal_mandate.canceled}, {@code seal_mandate.revoked} or {@code seal_mandate.expired}
 * @param createdAt when the event occurred
 * @param organizationId id of the organization
 * @param data payload of the event (the job, the version, the import, the envelope…)
 */
public record WebhookEvent(
		String id, String type, OffsetDateTime createdAt, String organizationId, Map<String, Object> data) {
	private static final ObjectMapper MAPPER = ApiClient.createDefaultObjectMapper();

	/**
	 * Whether the event is one of Sculdoc Sign ({@code envelope.*}, {@code recipient.*}), whose payload
	 * {@link #signData()} reads.
	 *
	 * @return true for an event of Sculdoc Sign
	 */
	public boolean isSignEvent() {
		return type != null && (type.startsWith("envelope.") || type.startsWith("recipient."));
	}

	/**
	 * The payload of an event of Sculdoc Sign, typed.
	 *
	 * @return the envelope, and the recipient, the reason or the digests
	 * @throws IllegalStateException the event is not one of Sculdoc Sign ({@link #isSignEvent()})
	 */
	public SignWebhookData signData() {
		if (!isSignEvent()) throw new IllegalStateException("not an event of Sculdoc Sign: " + type);
		return MAPPER.convertValue(data == null ? Map.of() : data, SignWebhookData.class);
	}
}
