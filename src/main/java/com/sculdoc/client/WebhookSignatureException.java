package com.sculdoc.client;

/** A webhook delivery whose signature or timestamp does not check out. */
public class WebhookSignatureException extends SculdocException {
	private static final long serialVersionUID = 1L;

	/**
	 * Creates the error.
	 *
	 * @param message why the delivery was refused
	 */
	public WebhookSignatureException(String message) {
		super(message);
	}
}
