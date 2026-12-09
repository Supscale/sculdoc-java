package com.sculdoc.client;

import com.sculdoc.client.generated.model.Job;

/** A job that ended in {@code failed}; {@code job().getError()} tells why. */
public class JobFailedException extends SculdocException {
	private static final long serialVersionUID = 1L;
	private final transient Job job;

	/**
	 * Creates the error.
	 *
	 * @param job the failed job
	 */
	public JobFailedException(Job job) {
		super("job " + job.getId() + " failed"
				+ (job.getError() == null ? "" : ": " + job.getError().getCode() + ": " + job.getError().getMessage()));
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
