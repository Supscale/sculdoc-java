package com.sculdoc.client;

/**
 * Options of one request: an idempotency key (renders, jobs). A replay with the same key within 24 hours returns the
 * first result; the same key with a different request is a {@link ConflictException}.
 */
public class RequestOptions {
	private String idempotencyKey;

	/** Options without idempotency key. */
	public RequestOptions() {}

	/**
	 * Options with an idempotency key.
	 *
	 * @param key the key (unique per logical operation, e.g. the number of an invoice)
	 * @return the options
	 */
	public static RequestOptions idempotencyKey(String key) {
		return new RequestOptions().withIdempotencyKey(key);
	}

	/**
	 * Sets the idempotency key.
	 *
	 * @param key the key
	 * @return these options
	 */
	public RequestOptions withIdempotencyKey(String key) {
		this.idempotencyKey = key;
		return this;
	}

	/**
	 * The idempotency key.
	 *
	 * @return the key, or null
	 */
	public String getIdempotencyKey() {
		return idempotencyKey;
	}
}
