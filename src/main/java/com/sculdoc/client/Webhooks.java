package com.sculdoc.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sculdoc.client.generated.ApiClient;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Receiving webhooks and job callbacks: each delivery is a POST of a JSON envelope signed with HMAC-SHA256 over
 * {@code <timestamp>.<raw body>} ({@code X-Sculdoc-Signature: t=<unix seconds>,v1=<hex>}). Check the signature on the
 * raw body (before any JSON parsing), refuse old timestamps (replays) and dedupe on the event id.
 */
public final class Webhooks {
	/** Header carrying the signature of a delivery. */
	public static final String SIGNATURE_HEADER = "X-Sculdoc-Signature";

	/** Largest accepted gap between the timestamp of a delivery and now. */
	public static final Duration DEFAULT_TOLERANCE = Duration.ofMinutes(5);
	private static final ObjectMapper MAPPER = ApiClient.createDefaultObjectMapper();

	private Webhooks() {}

	/**
	 * {@link #verify(String, String, String, Duration, Instant)} with a tolerance of 5 minutes, now.
	 *
	 * @param secret the {@code whsec_…} secret of the subscription, or the callback secret of the organization
	 * @param signatureHeader value of the {@code X-Sculdoc-Signature} header
	 * @param rawBody the raw body of the request, before any JSON parsing
	 * @return the event
	 * @throws WebhookSignatureException malformed header, timestamp out of tolerance or signature mismatch
	 */
	public static WebhookEvent verify(String secret, String signatureHeader, String rawBody) {
		return verify(secret, signatureHeader, rawBody, DEFAULT_TOLERANCE, Instant.now());
	}

	/**
	 * Verifies a delivery and returns its event.
	 *
	 * @param secret the {@code whsec_…} secret of the subscription, or the callback secret of the organization for the
	 *     {@code callbackUrl} of a job
	 * @param signatureHeader value of the {@code X-Sculdoc-Signature} header
	 * @param rawBody the raw body of the request, before any JSON parsing
	 * @param tolerance largest accepted gap between the timestamp of the delivery and {@code now}
	 * @param now the current time
	 * @return the event
	 * @throws WebhookSignatureException malformed header, timestamp out of tolerance or signature mismatch
	 */
	public static WebhookEvent verify(
			String secret, String signatureHeader, String rawBody, Duration tolerance, Instant now) {
		Long t = null;
		String v1 = null;
		for (String part : (signatureHeader == null ? "" : signatureHeader).split(",")) {
			int i = part.indexOf('=');
			if (i < 0) continue;
			String key = part.substring(0, i).trim();
			String value = part.substring(i + 1).trim();
			if (key.equals("t")) {
				try {
					t = Long.valueOf(value);
				} catch (NumberFormatException e) {
					throw new WebhookSignatureException("malformed signature header");
				}
			} else if (key.equals("v1")) v1 = value;
		}
		if (t == null || v1 == null || v1.isEmpty()) throw new WebhookSignatureException("malformed signature header");
		if (Math.abs(now.getEpochSecond() - t) > tolerance.getSeconds())
			throw new WebhookSignatureException("timestamp out of tolerance");
		byte[] expected;
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			expected = HexFormat.of().formatHex(mac.doFinal((t + "." + rawBody).getBytes(StandardCharsets.UTF_8)))
					.getBytes(StandardCharsets.US_ASCII);
		} catch (GeneralSecurityException e) {
			throw new SculdocException("HMAC-SHA256 unavailable", e);
		}
		byte[] given = v1.toLowerCase(java.util.Locale.ROOT).getBytes(StandardCharsets.US_ASCII);
		if (!MessageDigest.isEqual(expected, given)) throw new WebhookSignatureException("signature mismatch");
		try {
			return MAPPER.readValue(rawBody, WebhookEvent.class);
		} catch (Exception e) {
			throw new WebhookSignatureException("signed body is not a webhook envelope: " + e.getMessage());
		}
	}
}
