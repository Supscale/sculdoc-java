package com.sculdoc.client;

import java.time.Duration;

/**
 * Polling of a job: the initial delay is doubled after each poll up to the maximum delay, until the timeout (500 ms,
 * 15 s and 10 minutes by default).
 */
public class WaitOptions {
	private Duration timeout = Duration.ofMinutes(10);
	private Duration initialDelay = Duration.ofMillis(500);
	private Duration maxDelay = Duration.ofSeconds(15);

	/** The default options. */
	public WaitOptions() {}

	/**
	 * How long to wait before giving up with {@link JobTimeoutException} (the job goes on).
	 *
	 * @param timeout the timeout
	 * @return these options
	 */
	public WaitOptions timeout(Duration timeout) {
		this.timeout = timeout;
		return this;
	}

	/**
	 * Delay before the second poll.
	 *
	 * @param initialDelay the delay
	 * @return these options
	 */
	public WaitOptions initialDelay(Duration initialDelay) {
		this.initialDelay = initialDelay;
		return this;
	}

	/**
	 * Longest delay between two polls.
	 *
	 * @param maxDelay the delay
	 * @return these options
	 */
	public WaitOptions maxDelay(Duration maxDelay) {
		this.maxDelay = maxDelay;
		return this;
	}

	/**
	 * The timeout.
	 *
	 * @return the timeout
	 */
	public Duration getTimeout() {
		return timeout;
	}

	/**
	 * The initial delay.
	 *
	 * @return the delay
	 */
	public Duration getInitialDelay() {
		return initialDelay;
	}

	/**
	 * The longest delay.
	 *
	 * @return the delay
	 */
	public Duration getMaxDelay() {
		return maxDelay;
	}
}
