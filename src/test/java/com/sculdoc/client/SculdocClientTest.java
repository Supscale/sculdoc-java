package com.sculdoc.client;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sculdoc.client.FakeApi.Answer;
import com.sculdoc.client.generated.model.AppliedRetention;
import com.sculdoc.client.generated.model.Job;
import com.sculdoc.client.generated.model.JobRequest;
import com.sculdoc.client.generated.model.RetentionRequest;
import com.sculdoc.client.generated.model.ValidateRequestVersion;
import com.sculdoc.client.generated.model.Warning;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SculdocClientTest {
	private static final byte[] PDF = "%PDF-1.7 fake".getBytes(StandardCharsets.US_ASCII);
	private static final ObjectMapper JSON = new ObjectMapper();

	private FakeApi api;
	private SculdocClient client;
	private final List<Warning> warned = new CopyOnWriteArrayList<>();

	@BeforeEach
	void start() throws Exception {
		api = new FakeApi();
		client = SculdocClient.builder().baseUrl(api.url() + "/").apiKey("sk_test").onWarning(warned::add).build();
	}

	@AfterEach
	void stop() {
		api.close();
	}

	/** A data class of a template version, as sdk-gen generates them: Jackson annotations, Java time types. */
	static final class CertificateData {
		@JsonProperty("number")
		public String number = "C-1";

		@JsonProperty("issuedOn")
		public LocalDate issuedOn = LocalDate.of(2026, 10, 4);

		@JsonProperty("note")
		public String note; // null: not sent
	}

	static String job(String status) {
		return "{\"id\":\"job_01\",\"status\":\"" + status + "\",\"queue\":\"light\",\"templateId\":\"t\",\"version\":1,"
				+ "\"profile\":\"standard\",\"callerType\":\"api_key\",\"callerId\":\"k\",\"idempotencyKey\":null,"
				+ "\"callbackUrl\":null,\"renderId\":null,"
				+ ("failed".equals(status) ? "\"error\":{\"code\":\"render.timeout\",\"message\":\"too long\"}," : "\"error\":null,")
				+ "\"output\":null,\"progress\":null,\"createdAt\":\"2026-10-04T12:00:00.000Z\",\"startedAt\":null,"
				+ "\"finishedAt\":null,\"warnings\":[]}";
	}

	@Test
	void rendersAPinnedVersionAsAStream(@TempDir Path dir) throws Exception {
		api.on("POST /v1/renders", new Answer(200, Map.of(
				"Content-Type", "application/pdf",
				"x-sculdoc-render-id", "rnd_01",
				"x-sculdoc-version-resolved", "1",
				"x-sculdoc-pages", "2",
				"x-sculdoc-pdf-sha256", "abc"), PDF));
		try (RenderedPdf pdf = client.render("certificat", 1, new CertificateData(),
				new RenderOptions().profile("archive").sealLevel("b-t").withIdempotencyKey("idem-1"))) {
			assertEquals("rnd_01", pdf.renderId());
			assertEquals(1, pdf.version());
			assertEquals(2, pdf.pages());
			assertEquals("abc", pdf.sha256());
			assertTrue(pdf.warnings().isEmpty());
			assertArrayEquals(PDF, Files.readAllBytes(pdf.writeTo(dir.resolve("out.pdf"))));
		}
		FakeApi.Received r = api.received.get(0);
		assertEquals("/v1/renders", r.path());
		assertEquals(List.of("sk_test"), r.headers().get("X-api-key"));
		assertEquals(List.of("application/pdf"), r.headers().get("Accept"));
		assertEquals(List.of("idem-1"), r.headers().get("Idempotency-key"));
		JsonNode body = JSON.readTree(r.body());
		assertEquals("certificat", body.get("template").asText());
		assertEquals(1, body.get("version").asInt());
		assertEquals("archive", body.get("profile").asText());
		assertEquals("b-t", body.get("seal").get("level").asText());
		assertEquals("2026-10-04", body.get("data").get("issuedOn").asText());
		assertTrue(body.get("data").get("note") == null, "null fields of the data are not sent");
		assertTrue(!body.has("retention"), "no retention unless asked");
		assertTrue(warned.isEmpty());
	}

	@Test
	void sendsTheRetentionAndReadsTheOneApplied() throws Exception {
		api.on("POST /v1/renders", new Answer(200, Map.of(
				"Content-Type", "application/pdf",
				"x-sculdoc-render-id", "rnd_03",
				"x-sculdoc-retention", "until_download"), PDF));
		try (RenderedPdf pdf = client.render("certificat", 1, Map.of(), new RenderOptions().retentionUntilDownload())) {
			assertEquals("until_download", pdf.retention());
		}
		try (RenderedPdf pdf = client.render("certificat", 1, Map.of(), new RenderOptions().retentionDays(30))) {
			assertArrayEquals(PDF, pdf.bytes());
		}
		try (RenderedPdf pdf = client.render("certificat", 1, Map.of(), new RenderOptions().retentionNone())) {
			assertArrayEquals(PDF, pdf.bytes());
		}
		assertEquals("{\"mode\":\"until_download\"}", JSON.readTree(api.received.get(0).body()).get("retention").toString());
		assertEquals("{\"mode\":\"days\",\"days\":30}", JSON.readTree(api.received.get(1).body()).get("retention").toString());
		assertEquals("{\"mode\":\"none\"}", JSON.readTree(api.received.get(2).body()).get("retention").toString());
		api.on("POST /v1/jobs", Answer.json(202, job("queued")));
		client.submitJob(new JobRequest().template("certificat").version(new ValidateRequestVersion(1)).data(Map.of())
				.retention(new RetentionRequest().mode(RetentionRequest.ModeEnum.UNTIL_DOWNLOAD)));
		assertEquals("{\"mode\":\"until_download\"}", JSON.readTree(api.received.get(3).body()).get("retention").toString());
	}

	@Test
	void reportsAnUnpinnedVersion() {
		api.on("POST /v1/renders", new Answer(200, Map.of(
				"x-sculdoc-render-id", "rnd_02",
				"x-sculdoc-version-resolved", "3",
				"x-sculdoc-warning", "version.latest"), PDF));
		var request = new com.sculdoc.client.generated.model.RenderRequest()
				.template("certificat")
				.version(new ValidateRequestVersion("latest"))
				.data(Map.of("x", 1));
		try (RenderedPdf pdf = client.render(request)) {
			assertArrayEquals(PDF, pdf.bytes());
			assertEquals(3, pdf.version());
			assertEquals(1, pdf.warnings().size());
		}
		assertEquals(1, warned.size());
		assertEquals("version.latest", warned.get(0).getCode());
		assertEquals("version \"latest\" resolved to 3: pin a version number in production", warned.get(0).getMessage());
	}

	@Test
	void waitsForAJobWithBackoff() {
		api.on("POST /v1/jobs", Answer.json(202, job("queued")));
		api.on("GET /v1/jobs/job_01",
				Answer.json(200, job("queued")), Answer.json(200, job("running")), Answer.json(200, job("succeeded")));
		WaitOptions fast = new WaitOptions().initialDelay(Duration.ofMillis(5)).maxDelay(Duration.ofMillis(10));
		Job done = client.runJob(new JobRequest().template("certificat").version(new ValidateRequestVersion(1)), fast);
		assertEquals(Job.StatusEnum.SUCCEEDED, done.getStatus());
		assertEquals(4, api.received.size());
		assertEquals(List.of("sk_test"), api.received.get(1).headers().get("X-api-key"));
	}

	@Test
	void reportsAFailedOrUnfinishedJob() {
		api.on("GET /v1/jobs/job_01", Answer.json(200, job("failed")));
		JobFailedException failed = assertThrows(JobFailedException.class, () -> client.waitForJob("job_01"));
		assertEquals("render.timeout", failed.job().getError().getCode());
		api.on("GET /v1/jobs/job_01", Answer.json(200, job("running")));
		WaitOptions brief = new WaitOptions().timeout(Duration.ofMillis(30)).initialDelay(Duration.ofMillis(5));
		JobTimeoutException timeout = assertThrows(JobTimeoutException.class, () -> client.waitForJob("job_01", brief));
		assertEquals(Job.StatusEnum.RUNNING, timeout.job().getStatus());
	}

	@Test
	void typesTheErrors() {
		api.on("GET /v1/templates/inconnu/versions/1/schema", Answer.json(404,
				"{\"error\":{\"code\":\"not_found\",\"message\":\"template not found\",\"issues\":[]},\"requestId\":\"req_1\"}"));
		NotFoundException missing = assertThrows(NotFoundException.class, () -> client.schema("inconnu", 1));
		assertEquals("not_found", missing.code());
		assertEquals("req_1", missing.requestId());
		assertEquals(404, missing.status());

		api.on("POST /v1/renders", Answer.json(422,
				"{\"error\":{\"code\":\"validation\",\"message\":\"data refused\",\"issues\":[{\"path\":\"$.customer.name\",\"message\":\"required\"}]},\"requestId\":\"req_2\"}"));
		ValidationException invalid = assertThrows(ValidationException.class,
				() -> client.render("certificat", 1, Map.of(), null));
		assertEquals(List.of(new Issue("$.customer.name", "required")), invalid.issues());

		api.on("POST /v1/jobs", Answer.json(429,
				"{\"error\":{\"code\":\"rate_limited\",\"message\":\"slow down\",\"issues\":[],\"retryAfter\":7},\"requestId\":\"r\"}",
				Map.of("Retry-After", "7")));
		RateLimitException limited = assertThrows(RateLimitException.class,
				() -> client.submitJob(new JobRequest().template("certificat")));
		assertEquals(7, limited.retryAfter());

		api.on("GET /v1/jobs/job_02", new Answer(429, Map.of("Retry-After", "3"), "busy".getBytes(StandardCharsets.UTF_8)));
		RateLimitException proxy = assertThrows(RateLimitException.class, () -> client.getJob("job_02"));
		assertEquals(3, proxy.retryAfter());
		assertEquals("http.429", proxy.code());

		api.on("GET /v1/templates/vieux/versions/1", Answer.json(410,
				"{\"error\":{\"code\":\"version.archived\",\"message\":\"archived\",\"issues\":[]},\"requestId\":\"r\"}"));
		assertInstanceOf(GoneException.class, assertThrows(SculdocApiException.class, () -> client.version("vieux", 1)));

		api.on("GET /v1/documents/rnd_01", Answer.json(410,
				"{\"error\":{\"code\":\"document.not_retained\",\"message\":\"not kept\",\"issues\":[]},\"requestId\":\"r\","
						+ "\"render\":{\"id\":\"rnd_01\",\"status\":\"succeeded\",\"pdfSha256\":\"ab\",\"manifest\":{\"engine\":\"typst\"},"
						+ "\"retention\":{\"mode\":\"none\",\"days\":null,\"until\":null,\"downloadedAt\":null},"
						+ "\"documentStored\":false,\"createdAt\":\"2026-11-28T12:00:00.000Z\"}}"));
		GoneException notRetained = assertThrows(GoneException.class, () -> client.getDocument("rnd_01"));
		assertEquals("document.not_retained", notRetained.code());
		assertEquals("ab", notRetained.render().getPdfSha256());
		assertEquals(AppliedRetention.ModeEnum.NONE, notRetained.render().getRetention().getMode());
	}

	@Test
	void readsContractsAndValidates() {
		api.on("GET /v1/templates/certificat/versions/2/schema",
				Answer.json(200, "{\"type\":\"object\",\"required\":[\"number\"]}"));
		assertEquals(List.of("number"), client.schema("certificat", 2).get("required"));
		api.on("POST /v1/validate", Answer.json(200,
				"{\"valid\":false,\"issues\":[{\"path\":\"$.number\",\"message\":\"required\"}],\"warnings\":[]}"));
		var v = client.validate("certificat", 2, Map.of());
		assertEquals(false, v.getValid());
		assertEquals("$.number", v.getIssues().get(0).getPath());
		assertNull(api.received.get(1).query());
	}

	@Test
	void leavesOutTheEmptyDefaultsOfTheGeneratedModels() throws Exception {
		// an empty `ir` would be validated instead of the data, an empty `items` read as an empty batch
		api.on("POST /v1/validate", Answer.json(200, "{\"valid\":true,\"issues\":[],\"warnings\":[]}"));
		client.validate("certificat", 2, Map.of("number", "C-1"));
		JsonNode validate = JSON.readTree(api.received.get(0).body());
		assertTrue(validate.has("data") && !validate.has("ir"), validate.toString());
		api.on("POST /v1/jobs", Answer.json(202, job("queued")));
		client.submitJob(new JobRequest().template("certificat").version(new ValidateRequestVersion(1)).data(Map.of()));
		JsonNode submitted = JSON.readTree(api.received.get(1).body());
		assertTrue(submitted.has("data") && !submitted.has("items"), submitted.toString());
	}
}
