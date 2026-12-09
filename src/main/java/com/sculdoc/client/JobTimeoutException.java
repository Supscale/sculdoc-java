package com.sculdoc.client;

import com.sculdoc.client.generated.model.Job;

/** {@code waitForJob} gave up before the job ended (the job goes on: wait again or use a webhook). */
public class JobTimeoutException extends SculdocException {
	private static final long serialVersionUID = 1L;
	private final transient Job job;

	/**
	 * Creates the error.
	 *
	 * @param job the unfinished job
	 */
	public JobTimeoutException(Job job) {
		super("job " + job.getId() + " still " + job.getStatus() + " after the wait timeout");
		this.job = job;
	}

	/**
	 * The job, as last read from the API.
	 *
	 * @return the job
	 */
	public Job job() {
		return job;
	}
}
