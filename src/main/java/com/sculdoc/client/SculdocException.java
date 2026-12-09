package com.sculdoc.client;

/** Base class of every error thrown by the Sculdoc client (unchecked). */
public class SculdocException extends RuntimeException {
	private static final long serialVersionUID = 1L;

	/**
	 * Creates an error.
	 *
	 * @param message what went wrong
	 */
	public SculdocException(String message) {
		super(message);
	}

	/**
	 * Creates an error with its cause.
	 *
	 * @param message what went wrong
	 * @param cause the underlying failure
	 */
	public SculdocException(String message, Throwable cause) {
		super(message, cause);
	}
}
