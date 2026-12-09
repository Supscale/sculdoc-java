package com.sculdoc.client;

import com.sculdoc.client.generated.model.RetentionRequest;

/**
 * Options of a render built from a template, a pinned version and data: output profile, locale, seal (PAdES, last
 * step of the chain), retention of the document and idempotency key.
 */
public class RenderOptions extends RequestOptions {
	/** Options with the defaults of the template. */
	public RenderOptions() {}

	private String profile;
	private String locale;
	private boolean seal;
	private String sealLevel;
	private RetentionRequest retention;

	/**
	 * Output profile: {@code standard}, {@code archive} (PDF/A) or {@code accessible} (PDF/UA); the profile of the
	 * template otherwise.
	 *
	 * @param profile the profile
	 * @return these options
	 */
	public RenderOptions profile(String profile) {
		this.profile = profile;
		return this;
	}

	/**
	 * Locale of the formatting of dates, numbers and amounts, e.g. {@code en-GB}; the locale of the template otherwise.
	 *
	 * @param locale a BCP 47 language tag
	 * @return these options
	 */
	public RenderOptions locale(String locale) {
		this.locale = locale;
		return this;
	}

	/**
	 * Applies the advanced electronic seal (PAdES) of the organization at its default level.
	 *
	 * @return these options
	 */
	public RenderOptions seal() {
		this.seal = true;
		return this;
	}

	/**
	 * Applies the advanced electronic seal (PAdES) at this level.
	 *
	 * @param level {@code b-t} or {@code b-lta}
	 * @return these options
	 */
	public RenderOptions sealLevel(String level) {
		this.seal = true;
		this.sealLevel = level;
		return this;
	}

	/**
	 * Retention {@code none}: the PDF is handed back in the response and never stored (its journal, manifest and
	 * SHA-256 are kept).
	 *
	 * @return these options
	 */
	public RenderOptions retentionNone() {
		this.retention = new RetentionRequest().mode(RetentionRequest.ModeEnum.NONE);
		return this;
	}

	/**
	 * Retention {@code until_download}: the PDF is deleted after its first download, 24 hours at the latest; the
	 * synchronous PDF response is that download.
	 *
	 * @return these options
	 */
	public RenderOptions retentionUntilDownload() {
		this.retention = new RetentionRequest().mode(RetentionRequest.ModeEnum.UNTIL_DOWNLOAD);
		return this;
	}

	/**
	 * Retention {@code days}: the PDF is kept this many days, at most what the plan keeps
	 * ({@code 422 retention.exceeds_plan}).
	 *
	 * @param days 1 to 3653
	 * @return these options
	 */
	public RenderOptions retentionDays(int days) {
		this.retention = new RetentionRequest().mode(RetentionRequest.ModeEnum.DAYS).days(days);
		return this;
	}

	/**
	 * Idempotency key: a replay within 24 hours returns the first result.
	 *
	 * @param key the key
	 * @return these options
	 */
	@Override
	public RenderOptions withIdempotencyKey(String key) {
		super.withIdempotencyKey(key);
		return this;
	}

	/**
	 * The output profile.
	 *
	 * @return the profile, or null for the profile of the template
	 */
	public String getProfile() {
		return profile;
	}

	/**
	 * The locale.
	 *
	 * @return the locale, or null for the locale of the template
	 */
	public String getLocale() {
		return locale;
	}

	/**
	 * Whether the document is sealed.
	 *
	 * @return true when a seal is requested
	 */
	public boolean isSeal() {
		return seal;
	}

	/**
	 * The level of the seal.
	 *
	 * @return {@code b-t}, {@code b-lta}, or null for the default level
	 */
	public String getSealLevel() {
		return sealLevel;
	}

	/**
	 * The retention asked.
	 *
	 * @return the retention, or null for the setting of the organization
	 */
	public RetentionRequest getRetention() {
		return retention;
	}
}
