package com.sculdoc.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Payload of the webhook events of Sculdoc Sign ({@code envelope.*}, {@code recipient.*}), from
 * {@link WebhookEvent#signData()}: the envelope, and the recipient ({@code recipient.*}, {@code envelope.viewed}), the
 * reason ({@code recipient.declined}, {@code envelope.canceled}) or the digests ({@code envelope.completed}).
 *
 * @param envelopeId id of the envelope
 * @param title title of the envelope
 * @param status state of the envelope after the event: {@code sent}, {@code completed}, {@code declined},
 *     {@code expired} or {@code canceled}
 * @param recipientId id of the recipient ({@code recipient.*}, {@code envelope.viewed}), else null
 * @param email e-mail address of the recipient ({@code recipient.*}, {@code envelope.viewed}), else null
 * @param reason reason of a decline or of a cancellation, or null
 * @param finalSha256 SHA-256 of the final document ({@code envelope.completed}), else null
 * @param proofSha256 SHA-256 of the evidence file ({@code envelope.completed}), else null
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SignWebhookData(
		String envelopeId,
		String title,
		String status,
		String recipientId,
		String email,
		String reason,
		String finalSha256,
		String proofSha256) {}
