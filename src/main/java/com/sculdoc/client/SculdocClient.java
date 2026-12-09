package com.sculdoc.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sculdoc.client.generated.ApiClient;
import com.sculdoc.client.generated.ApiException;
import com.sculdoc.client.generated.api.JobsApi;
import com.sculdoc.client.generated.api.PreviewsApi;
import com.sculdoc.client.generated.api.RendersApi;
import com.sculdoc.client.generated.api.TemplatesApi;
import com.sculdoc.client.generated.api.VersionsApi;
import com.sculdoc.client.generated.model.Document;
import com.sculdoc.client.generated.model.Job;
import com.sculdoc.client.generated.model.JobAccepted;
import com.sculdoc.client.generated.model.JobOutput;
import com.sculdoc.client.generated.model.JobRequest;
import com.sculdoc.client.generated.model.ListJobItems200Response;
import com.sculdoc.client.generated.model.RenderDetail;
import com.sculdoc.client.generated.model.RenderRequest;
import com.sculdoc.client.generated.model.RenderRequestSeal;
import com.sculdoc.client.generated.model.Template;
import com.sculdoc.client.generated.model.ValidateRequest;
import com.sculdoc.client.generated.model.ValidateRequestVersion;
import com.sculdoc.client.generated.model.Validation;
import com.sculdoc.client.generated.model.Version;
import com.sculdoc.client.generated.model.VersionSummary;
import com.sculdoc.client.generated.model.Warning;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Client of the Sculdoc API: a thin layer over the code generated from the OpenAPI document
 * ({@code com.sculdoc.client.generated}). API key authentication, synchronous renders streamed as PDF, jobs with
 * exponential backoff, contracts of template versions, Sculdoc Sign ({@link #sign()}), typed errors
 * ({@link SculdocApiException}), and the warnings of the API ({@code version.latest}: pin a version in production).
 *
 * <pre>{@code
 * SculdocClient client = SculdocClient.builder()
 *     .baseUrl("https://sculdoc.com")
 *     .apiKey(System.getenv("SCULDOC_API_KEY"))
 *     .build();
 * try (RenderedPdf pdf = client.render("invoice", 3, data, new RenderOptions())) {
 *     pdf.writeTo(Path.of("invoice.pdf"));
 * }
 * }</pre>
 *
 * <p>Errors are unchecked: {@link SculdocApiException} and its subclasses for the answers of the API,
 * {@link SculdocException} for transport failures. A client is thread-safe and meant to be shared.
 */
public final class SculdocClient {
	private static final String API_KEY_HEADER = "x-api-key";

	private final String base; // https://…/v1
	private final String apiKey;
	private final Duration timeout;
	private final HttpClient http;
	private final Consumer<Warning> onWarning;
	private final ApiClient apiClient;
	private final ObjectMapper mapper;
	private final Sign sign;

	private SculdocClient(Builder b) {
		Objects.requireNonNull(b.baseUrl, "baseUrl");
		Objects.requireNonNull(b.apiKey, "apiKey");
		this.base = b.baseUrl.replaceAll("/+$", "") + "/v1";
		this.apiKey = b.apiKey;
		this.timeout = b.timeout;
		this.http = b.httpClient != null
				? b.httpClient
				: HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
		this.onWarning = b.onWarning != null
				? b.onWarning
				: w -> System.err.println("sculdoc: " + w.getCode() + ": " + w.getMessage());
		this.mapper = ApiClient.createDefaultObjectMapper();
		HttpClient client = this.http;
		// the generated layer, on the same HttpClient, with the API key on every request
		this.apiClient = new ApiClient(HttpClient.newBuilder(), mapper, base) {
			@Override
			public HttpClient getHttpClient() {
				return client;
			}
		};
		this.apiClient.setRequestInterceptor(r -> r.header(API_KEY_HEADER, apiKey));
		this.apiClient.setReadTimeout(timeout);
		this.sign = new Sign(http, base, apiKey, timeout, mapper, apiClient);
	}

	/**
	 * Starts the configuration of a client.
	 *
	 * @return a new builder
	 */
	public static Builder builder() {
		return new Builder();
	}

	/** Configuration of a client: {@code baseUrl} (without {@code /v1}) and {@code apiKey} are required. */
	public static final class Builder {
		private String baseUrl;
		private String apiKey;
		private Duration timeout = Duration.ofMinutes(2);
		private HttpClient httpClient;
		private Consumer<Warning> onWarning;

		private Builder() {}

		/**
		 * Origin of the API, e.g. {@code https://sculdoc.com} (the client adds the {@code /v1} prefix).
		 *
		 * @param baseUrl origin of the API
		 * @return this builder
		 */
		public Builder baseUrl(String baseUrl) {
			this.baseUrl = baseUrl;
			return this;
		}

		/**
		 * API key of the organization ({@code sk_…}), sent in the {@code x-api-key} header.
		 *
		 * @param apiKey the API key
		 * @return this builder
		 */
		public Builder apiKey(String apiKey) {
			this.apiKey = apiKey;
			return this;
		}

		/**
		 * Timeout of each request (2 minutes by default).
		 *
		 * @param timeout the timeout
		 * @return this builder
		 */
		public Builder timeout(Duration timeout) {
			this.timeout = timeout;
			return this;
		}

		/**
		 * HTTP client to use (proxy, TLS, executor); by default a client with a 10-second connect timeout.
		 *
		 * @param httpClient the HTTP client
		 * @return this builder
		 */
		public Builder httpClient(HttpClient httpClient) {
			this.httpClient = httpClient;
			return this;
		}

		/**
		 * Receives the warnings of the API, e.g. {@code version.latest}; printed on {@code System.err} by default.
		 *
		 * @param onWarning the warning handler
		 * @return this builder
		 */
		public Builder onWarning(Consumer<Warning> onWarning) {
			this.onWarning = onWarning;
			return this;
		}

		/**
		 * Builds the client.
		 *
		 * @return the configured client
		 * @throws NullPointerException when {@code baseUrl} or {@code apiKey} is missing
		 */
		public SculdocClient build() {
			return new SculdocClient(this);
		}
	}

	/**
	 * Escape hatch: the generated layer configured with the API key, for any operation of the API (e.g.
	 * {@code new VersionsApi(client.apiClient()).checkPublication(…)}). Convert its errors with
	 * {@link SculdocApiException#of(ApiException)}.
	 *
	 * @return the generated API client
	 */
	public ApiClient apiClient() {
		return apiClient;
	}

	/** An operation of the generated layer, whose errors {@link #call(Call)} types. */
	@FunctionalInterface
	interface Call<T> {
		T run() throws ApiException;
	}

	static <T> T call(Call<T> c) {
		try {
			return c.run();
		} catch (ApiException e) {
			throw SculdocApiException.of(e);
		}
	}

	private void warn(List<Warning> warnings) {
		if (warnings != null) warnings.forEach(onWarning);
	}

	// ---- renders ---------------------------------------------------------------------------------------------------

	/**
	 * {@link #render(RenderRequest, RequestOptions)} without options.
	 *
	 * @param request the render request
	 * @return the PDF, streamed: close it
	 */
	public RenderedPdf render(RenderRequest request) {
		return render(request, new RequestOptions());
	}

	/**
	 * Renders {@code data} with a pinned version of a template. {@code data} is serialized by Jackson: a {@code Map},
	 * an annotated class, or the types generated by {@code sculdoc sdk generate --lang java}.
	 *
	 * @param template slug of the template
	 * @param version version number (pinned)
	 * @param data data following the contract of the version
	 * @param options profile, locale, seal, retention and idempotency key, or null
	 * @return the PDF, streamed: close it
	 * @throws ValidationException data refused by the contract of the version, or retention refused
	 *     ({@code retention.*})
	 * @throws GoneException replay of the idempotency key of a document not kept ({@code document.not_retained})
	 */
	public RenderedPdf render(String template, int version, Object data, RenderOptions options) {
		RenderOptions o = options != null ? options : new RenderOptions();
		RenderRequest request =
				new RenderRequest().template(template).version(new ValidateRequestVersion(version)).data(data);
		if (o.getProfile() != null) request.profile(RenderRequest.ProfileEnum.fromValue(o.getProfile()));
		if (o.getLocale() != null) request.locale(o.getLocale());
		if (o.isSeal())
			request.seal(o.getSealLevel() == null
					? new RenderRequestSeal()
					: new RenderRequestSeal().level(RenderRequestSeal.LevelEnum.fromValue(o.getSealLevel())));
		if (o.getRetention() != null) request.retention(o.getRetention());
		return render(request, o);
	}

	/**
	 * Synchronous render (light limits; larger documents go through jobs). The PDF is streamed: close the result.
	 * Warnings of the API (an unpinned version) go to {@code onWarning} and {@link RenderedPdf#warnings()}.
	 *
	 * @param request the render request
	 * @param options idempotency key, or null
	 * @return the PDF, streamed: close it
	 */
	public RenderedPdf render(RenderRequest request, RequestOptions options) {
		HttpRequest.Builder r = HttpRequest.newBuilder(URI.create(base + "/renders"))
				.timeout(timeout)
				.header(API_KEY_HEADER, apiKey)
				.header("Accept", "application/pdf")
				.header("Content-Type", "application/json");
		if (options != null && options.getIdempotencyKey() != null)
			r.header("idempotency-key", options.getIdempotencyKey());
		HttpResponse<InputStream> res;
		InputStream body;
		try {
			r.POST(HttpRequest.BodyPublishers.ofByteArray(mapper.writeValueAsBytes(request)));
			res = http.send(r.build(), HttpResponse.BodyHandlers.ofInputStream());
			body = ApiClient.getResponseBody(res);
			if (res.statusCode() / 100 != 2) {
				String text;
				try (InputStream in = body) {
					text = in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8);
				}
				throw SculdocApiException.of(res.statusCode(), res.headers(), text);
			}
		} catch (IOException e) {
			throw new SculdocException("render request failed: " + e.getMessage(), e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new SculdocException("render request interrupted", e);
		}
		Integer resolved = res.headers().firstValue("x-sculdoc-version-resolved").map(Integer::valueOf).orElse(null);
		List<Warning> warnings = new ArrayList<>();
		for (String code : res.headers().firstValue("x-sculdoc-warning").orElse("").split(",")) {
			if (code.isBlank()) continue;
			String c = code.trim();
			warnings.add(new Warning()
					.code(c)
					.message(c.equals("version.latest")
							? "version \"latest\" resolved to " + (resolved == null ? "?" : resolved)
									+ ": pin a version number in production"
							: c));
		}
		warn(warnings);
		return new RenderedPdf(
				res.headers().firstValue("x-sculdoc-render-id").orElse(""),
				resolved,
				res.headers().firstValue("x-sculdoc-pages").map(Integer::valueOf).orElse(null),
				res.headers().firstValue("x-sculdoc-pdf-sha256").filter(s -> !s.isEmpty()).orElse(null),
				res.headers().firstValue("x-sculdoc-retention").filter(s -> !s.isEmpty()).orElse(null),
				warnings,
				body != null ? body : InputStream.nullInputStream());
	}

	/**
	 * Details of a render: template, version, profile, pages, hashes, manifest.
	 *
	 * @param id id of the render
	 * @return the render
	 */
	public RenderDetail getRender(String id) {
		return call(() -> new RendersApi(apiClient).getRender(id));
	}

	/**
	 * Time-limited signed URL of a stored PDF; a document kept until its first download has a link of the API served
	 * once.
	 *
	 * @param id id of a render, or of an item of a batch
	 * @return the signed URL, its expiry, size and digest
	 * @throws GoneException document deleted ({@code document.expired}) or not kept ({@code document.not_retained},
	 *     with its render)
	 */
	public Document getDocument(String id) {
		return call(() -> new RendersApi(apiClient).getDocument(id));
	}

	// ---- jobs ------------------------------------------------------------------------------------------------------

	/**
	 * {@link #submitJob(JobRequest, RequestOptions)} without options.
	 *
	 * @param request the job request
	 * @return the accepted job
	 */
	public JobAccepted submitJob(JobRequest request) {
		return submitJob(request, new RequestOptions());
	}

	/**
	 * Asynchronous render, one document or a batch ({@code items}); a {@code callbackUrl} avoids polling.
	 *
	 * @param request the job request
	 * @param options idempotency key, or null
	 * @return the accepted job, to wait for with {@link #waitForJob(String)}
	 */
	public JobAccepted submitJob(JobRequest request, RequestOptions options) {
		// the generated model starts with an empty `items`, which the API reads as an empty batch
		if (request.getItems() != null && request.getItems().isEmpty()) request.setItems(null);
		String key = options == null ? null : options.getIdempotencyKey();
		JobAccepted job = call(() -> new JobsApi(apiClient).createJob(request, key));
		warn(job.getWarnings());
		return job;
	}

	/**
	 * Current state of a job.
	 *
	 * @param id id of the job
	 * @return the job
	 */
	public Job getJob(String id) {
		return call(() -> new JobsApi(apiClient).getJob(id));
	}

	/**
	 * {@link #waitForJob(String, WaitOptions)} with the default options (10 minutes at most).
	 *
	 * @param id id of the job
	 * @return the succeeded job
	 */
	public Job waitForJob(String id) {
		return waitForJob(id, new WaitOptions());
	}

	/**
	 * Polls with exponential backoff until the job ends: the succeeded job, else {@link JobFailedException} or
	 * {@link JobTimeoutException}.
	 *
	 * @param id id of the job
	 * @param options timeout and delays of the polling, or null
	 * @return the succeeded job
	 * @throws JobFailedException the job failed
	 * @throws JobTimeoutException the job did not end in time (it goes on)
	 */
	public Job waitForJob(String id, WaitOptions options) {
		WaitOptions o = options != null ? options : new WaitOptions();
		long deadline = System.nanoTime() + o.getTimeout().toNanos();
		long delay = o.getInitialDelay().toMillis();
		for (;;) {
			Job job = getJob(id);
			if (job.getStatus() == Job.StatusEnum.SUCCEEDED) return job;
			if (job.getStatus() == Job.StatusEnum.FAILED) throw new JobFailedException(job);
			long left = (deadline - System.nanoTime()) / 1_000_000;
			if (left <= 0) throw new JobTimeoutException(job);
			try {
				Thread.sleep(Math.min(delay, left));
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new SculdocException("wait for job " + id + " interrupted", e);
			}
			delay = Math.min(delay * 2, o.getMaxDelay().toMillis());
		}
	}

	/**
	 * {@link #submitJob} then {@link #waitForJob}, with the default wait options.
	 *
	 * @param request the job request
	 * @return the succeeded job
	 */
	public Job runJob(JobRequest request) {
		return runJob(request, new WaitOptions());
	}

	/**
	 * {@link #submitJob} then {@link #waitForJob(String, WaitOptions)}.
	 *
	 * @param request the job request
	 * @param options timeout and delays of the polling, or null
	 * @return the succeeded job
	 */
	public Job runJob(JobRequest request, WaitOptions options) {
		return waitForJob(submitJob(request).getId(), options);
	}

	/**
	 * Items of a batch, in the order of the request, one page at a time; null arguments are not sent.
	 *
	 * @param id id of the job
	 * @param status {@code queued}, {@code running}, {@code succeeded} or {@code failed}, or null for all
	 * @param limit page size (1 to 1000, 100 by default), or null
	 * @param cursor {@code nextCursor} of the previous page, or null for the first page
	 * @return the page: {@code getItems()} and {@code getNextCursor()} (null on the last page)
	 */
	public ListJobItems200Response jobItems(String id, String status, Integer limit, String cursor) {
		return call(() -> new JobsApi(apiClient).listJobItems(id, status, limit, cursor));
	}

	/**
	 * Signed URL of the ZIP archive or of the merged PDF of a succeeded batch.
	 *
	 * @param id id of the job
	 * @return the signed URL, its expiry, content type, size and digest
	 */
	public JobOutput jobOutput(String id) {
		return call(() -> new JobsApi(apiClient).getJobOutput(id));
	}

	// ---- Sculdoc Sign ----------------------------------------------------------------------------------------------

	/**
	 * Sculdoc Sign: any PDF (or a render of the organization) sent to recipients who sign it through the link e-mailed
	 * to them; the last signature seals the final document with its evidence file (webhook events {@code envelope.*},
	 * {@code recipient.*}). The calls need an API key with {@code sign} access.
	 *
	 * <pre>{@code
	 * SignEnvelopePlaced draft = client.sign().create(pdf, "agreement.pdf", new SignEnvelopeCreate()
	 *     .title("Service agreement")
	 *     .addRecipientsItem(new SignRecipientInput().key("client").name("Ada").email("ada@example.com")));
	 * client.sign().send(draft.getId());
	 * }</pre>
	 *
	 * @return the operations of Sculdoc Sign
	 */
	public Sign sign() {
		return sign;
	}

	// ---- contracts -------------------------------------------------------------------------------------------------

	/**
	 * Dry run: data checked against the contract of a pinned version, without rendering.
	 *
	 * @param template slug of the template
	 * @param version version number
	 * @param data the data to check
	 * @return the report: {@code getValid()} and the issues with their JSON paths
	 */
	public Validation validate(String template, int version, Object data) {
		return validate(
				new ValidateRequest().template(template).version(new ValidateRequestVersion(version)).data(data));
	}

	/**
	 * Dry run with a complete request (a version, and data or the name of a sample).
	 *
	 * @param request the validation request
	 * @return the report: {@code getValid()} and the issues with their JSON paths
	 */
	public Validation validate(ValidateRequest request) {
		// the generated model starts with an empty inline document `ir`, which the API would validate instead of the
		// data of the version
		if (request.getIr() != null && request.getIr().isEmpty()) request.setIr(null);
		Validation v = call(() -> new PreviewsApi(apiClient).validate(request));
		warn(v.getWarnings());
		return v;
	}

	/**
	 * Templates the API key can read.
	 *
	 * @return the templates
	 */
	public List<Template> templates() {
		return call(() -> new TemplatesApi(apiClient).listTemplates(null)).getTemplates();
	}

	/**
	 * Versions of a template, with their status and changelog.
	 *
	 * @param template slug or id of the template
	 * @return the versions
	 */
	public List<VersionSummary> versions(String template) {
		return call(() -> new VersionsApi(apiClient).listVersions(template)).getVersions();
	}

	/**
	 * A version by number or {@code latest}.
	 *
	 * @param template slug or id of the template
	 * @param ref version number, or {@code latest}
	 * @return the version
	 */
	public Version version(String template, String ref) {
		return call(() -> new VersionsApi(apiClient).getVersion(template, ref));
	}

	/**
	 * A version by number.
	 *
	 * @param template slug or id of the template
	 * @param version version number
	 * @return the version
	 */
	public Version version(String template, int version) {
		return version(template, String.valueOf(version));
	}

	/**
	 * Data contract of a version (JSON Schema 2020-12).
	 *
	 * @param template slug or id of the template
	 * @param ref version number, or {@code latest}
	 * @return the JSON Schema
	 */
	public Map<String, Object> schema(String template, String ref) {
		return call(() -> new VersionsApi(apiClient).getVersionSchema(template, ref));
	}

	/**
	 * Data contract of a version (JSON Schema 2020-12).
	 *
	 * @param template slug or id of the template
	 * @param version version number
	 * @return the JSON Schema
	 */
	public Map<String, Object> schema(String template, int version) {
		return schema(template, String.valueOf(version));
	}
}
