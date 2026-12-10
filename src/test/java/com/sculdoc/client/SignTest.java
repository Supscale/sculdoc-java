package com.sculdoc.client;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sculdoc.client.FakeApi.Answer;
import com.sculdoc.client.generated.model.SignEnvelopeCreate;
import com.sculdoc.client.generated.model.SignEnvelopePlaced;
import com.sculdoc.client.generated.model.SignEnvelopeUpdate;
import com.sculdoc.client.generated.model.SignRecipientUpdate;
import com.sculdoc.client.generated.model.SignEnvelopeStatus;
import com.sculdoc.client.generated.model.SignPreset;
import com.sculdoc.client.generated.model.SignRecipientInput;
import com.sculdoc.client.generated.model.SignVerification;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SignTest {
	private static final ObjectMapper JSON = new ObjectMapper();
	private static final String ENVELOPE = "{\"id\":\"env_1\",\"title\":\"Contract\",\"status\":\"draft\",\"recipients\":"
			+ "[{\"id\":\"rcp_1\",\"key\":\"client\",\"name\":\"Ada\",\"email\":\"ada@example.com\",\"level\":\"simple\","
			+ "\"verifications\":[\"email_link\"]}],\"fields\":[]}";
	private static final String VERIFICATION = "{\"verdict\":\"unsigned\",\"signatures\":[],\"record\":null}";

	private FakeApi api;
	private SculdocClient client;

	@BeforeEach
	void start() throws Exception {
		api = new FakeApi();
		client = SculdocClient.builder().baseUrl(api.url()).apiKey("sk_sign").build();
	}

	@AfterEach
	void stop() {
		api.close();
	}

	private static SignEnvelopeCreate contract() {
		return new SignEnvelopeCreate()
				.title("Contract")
				.recipients(List.of(new SignRecipientInput().name("Ada").email("ada@example.com")));
	}

	/** The parts of a multipart body: name, file name (or null), content type (or null) and content. */
	record Part(String name, String fileName, String contentType, String content) {}

	private static List<Part> parts(FakeApi.Received r) {
		String type = r.headers().get("Content-type").get(0);
		Matcher m = Pattern.compile("multipart/form-data; boundary=(.+)").matcher(type);
		assertTrue(m.matches(), type);
		String boundary = m.group(1);
		String body = r.body();
		assertTrue(body.endsWith("--" + boundary + "--\r\n"), body);
		List<Part> parts = new java.util.ArrayList<>();
		for (String chunk : body.split("--" + Pattern.quote(boundary))) {
			if (chunk.isEmpty() || chunk.startsWith("--")) continue;
			String part = chunk.substring(2, chunk.length() - 2); // CRLF after the boundary, before the next one
			int end = part.indexOf("\r\n\r\n");
			String headers = part.substring(0, end);
			Matcher name = Pattern.compile("name=\"([^\"]*)\"").matcher(headers);
			Matcher file = Pattern.compile("filename=\"([^\"]*)\"").matcher(headers);
			Matcher ct = Pattern.compile("Content-Type: (.+)").matcher(headers);
			assertTrue(name.find(), headers);
			parts.add(new Part(name.group(1), file.find() ? file.group(1) : null, ct.find() ? ct.group(1) : null,
					part.substring(end + 4)));
		}
		return parts;
	}

	@Test
	void createsAnEnvelopeFromAPdfUploadedAsMultipart() throws Exception {
		api.on("POST /v1/sign/envelopes", Answer.json(201, ENVELOPE));
		SignEnvelopePlaced env = client.sign().create("%PDF-1.7 fake".getBytes(StandardCharsets.US_ASCII),
				"contrat.pdf", contract().keepDocuments(false).renderId("rnd_ignored"));
		assertEquals(SignEnvelopeStatus.DRAFT, env.getStatus());
		assertEquals("client", env.getRecipients().get(0).getKey());
		FakeApi.Received r = api.received.get(0);
		assertEquals("POST", r.method());
		assertEquals("/v1/sign/envelopes", r.path());
		assertEquals(List.of("sk_sign"), r.headers().get("X-api-key"));
		List<Part> parts = parts(r);
		assertEquals(2, parts.size());
		assertEquals("envelope", parts.get(0).name());
		assertNull(parts.get(0).fileName());
		// unset fields, the defaults the generated models initialize and renderId are not sent
		assertEquals(JSON.readTree("{\"title\":\"Contract\",\"recipients\":[{\"name\":\"Ada\",\"email\":\"ada@example.com\"}],"
				+ "\"keepDocuments\":false}"), JSON.readTree(parts.get(0).content()));
		assertEquals("document", parts.get(1).name());
		assertEquals("contrat.pdf", parts.get(1).fileName());
		assertEquals("application/pdf", parts.get(1).contentType());
		assertEquals("%PDF-1.7 fake", parts.get(1).content());
	}

	@Test
	void sendsTheOptionsSetAndTheEmptyListsGivenAsNone() throws Exception {
		api.on("POST /v1/sign/envelopes", Answer.json(201, ENVELOPE));
		client.sign().fromRender("rnd_1", new SignEnvelopeCreate()
				.title("Lease")
				.documentType(SignEnvelopeCreate.DocumentTypeEnum.RESIDENTIAL_LEASE)
				.levelAcknowledged(true)
				.locale(SignEnvelopeCreate.LocaleEnum.EN)
				.reminderDays(Sign.none())
				.recipients(List.of(
						new SignRecipientInput().key("client").name("Ada").email("ada@example.com")
								.preset(SignPreset.SIMPLE),
						new SignRecipientInput().name("Grace").email("grace@example.com").verifications(Sign.none())))
				.send(true));
		FakeApi.Received r = api.received.get(0);
		assertEquals(List.of("application/json"), r.headers().get("Content-type"));
		assertEquals(JSON.readTree("{\"title\":\"Lease\",\"documentType\":\"residential-lease\",\"levelAcknowledged\":true,"
				+ "\"locale\":\"en\",\"reminderDays\":[],\"recipients\":[{\"key\":\"client\",\"name\":\"Ada\","
				+ "\"email\":\"ada@example.com\",\"preset\":\"simple\"},{\"name\":\"Grace\",\"email\":\"grace@example.com\","
				+ "\"verifications\":[]}],\"send\":true,\"renderId\":\"rnd_1\"}"), JSON.readTree(r.body()));
	}

	@Test
	void callsTheRoutesOfAnEnvelope() throws Exception {
		byte[] pdf = "%PDF".getBytes(StandardCharsets.US_ASCII);
		api.on("GET /v1/sign/envelopes/env 1/document", new Answer(200, Map.of("Content-Type", "application/pdf"), pdf));
		api.on("POST /v1/sign/envelopes/env 1/cancel", Answer.json(200, ENVELOPE));
		api.on("POST /v1/sign/envelopes/env_1/remind", Answer.json(200, "{\"reminded\":1}"));
		api.on("GET /v1/sign/envelopes", Answer.json(200, "{\"items\":[],\"nextCursor\":null}"));
		api.on("POST /v1/sign/envelopes/env_1/recipients/rcp_1/otp/unblock", Answer.json(200, ENVELOPE));
		api.on("POST /v1/sign/envelopes/env_1/recipients/rcp_1/signing-url",
				Answer.json(200, "{\"url\":\"https://sculdoc.test/s/abc\",\"expiresAt\":\"2026-12-01T13:00:00.000Z\"}"));
		api.on("POST /v1/sign/envelopes/env_1/recipients/rcp_1/reassign", Answer.json(200, ENVELOPE));
		api.on("GET /v1/sign/envelopes/env_1/pages/0", new Answer(200, Map.of("Content-Type", "image/png"), pdf));

		assertArrayEquals(pdf, client.sign().document("env 1"));
		FakeApi.Received document = api.received.get(0);
		assertEquals("GET", document.method());
		assertEquals("version=final", document.query());
		assertEquals(List.of("application/pdf"), document.headers().get("Accept"));
		assertEquals(List.of("sk_sign"), document.headers().get("X-api-key"));

		client.sign().cancel("env 1", "Mistake");
		assertEquals("{\"reason\":\"Mistake\"}", api.received.get(1).body());
		client.sign().cancel("env 1");
		assertEquals("{\"reason\":null}", api.received.get(2).body());

		assertEquals(1, client.sign().remind("env_1", List.of("rcp_1")).getReminded());
		assertEquals("{\"recipientIds\":[\"rcp_1\"]}", api.received.get(3).body());
		client.sign().remind("env_1");
		assertEquals("", api.received.get(4).body());

		client.sign().list(SignEnvelopeStatus.SENT, "ada", LocalDate.of(2026, 11, 1), null, 20, null);
		assertEquals("status=sent&q=ada&from=2026-11-01&limit=20", api.received.get(5).query());

		client.sign().unblockOtp("env_1", "rcp_1");
		assertEquals("POST", api.received.get(6).method());
		assertEquals("/v1/sign/envelopes/env_1/recipients/rcp_1/otp/unblock", api.received.get(6).path());

		assertEquals("https://sculdoc.test/s/abc", client.sign().signingUrl("env_1", "rcp_1").getUrl());

		client.sign().reassign("env_1", "rcp_1", "ada@example.org");
		assertEquals(JSON.readTree("{\"email\":\"ada@example.org\"}"), JSON.readTree(api.received.get(8).body()));

		assertArrayEquals(pdf, client.sign().page("env_1", 0));
		assertEquals("width=1000", api.received.get(9).query());
		assertEquals(List.of("image/png"), api.received.get(9).headers().get("Accept"));
	}

	@Test
	void verifiesASignedPdfOrADigest() throws Exception {
		api.on("POST /v1/sign/public/verify", Answer.json(200, VERIFICATION));
		SignVerification v = client.sign().verify("%PDF".getBytes(StandardCharsets.US_ASCII), "final.pdf");
		assertEquals(SignVerification.VerdictEnum.UNSIGNED, v.getVerdict());
		List<Part> parts = parts(api.received.get(0));
		assertEquals(1, parts.size());
		assertEquals("document", parts.get(0).name());
		assertEquals("final.pdf", parts.get(0).fileName());
		assertEquals("application/pdf", parts.get(0).contentType());

		client.sign().verifyDigest("env_1", "a".repeat(64));
		FakeApi.Received r = api.received.get(1);
		assertEquals(List.of("application/json"), r.headers().get("Content-type"));
		assertEquals(JSON.readTree("{\"envelopeId\":\"env_1\",\"sha256\":\"" + "a".repeat(64) + "\"}"),
				JSON.readTree(r.body()));
	}

	@Test
	void changesADraftBeforeItIsSent() throws Exception {
		api.on("PATCH /v1/sign/envelopes/env_1", Answer.json(200, ENVELOPE));
		client.sign().update("env_1", new SignEnvelopeUpdate().title("Devis v2")
				.addRecipientsItem(new SignRecipientUpdate().id("rcp_1").name("Ada").email("ada@example.com")));
		FakeApi.Received r = api.received.get(0);
		assertEquals("PATCH", r.method());
		assertEquals("/v1/sign/envelopes/env_1", r.path());
		assertEquals("Devis v2", JSON.readTree(r.body()).get("title").asText());
		assertEquals("rcp_1", JSON.readTree(r.body()).get("recipients").get(0).get("id").asText());
	}

	@Test
	void typesTheErrorsOfSign() {
		api.on("POST /v1/sign/envelopes/env_1/send", Answer.json(409,
				"{\"error\":{\"code\":\"sign.not_draft\",\"message\":\"not a draft\",\"issues\":[]},\"requestId\":\"req_9\"}"));
		ConflictException e = assertThrows(ConflictException.class, () -> client.sign().send("env_1"));
		assertEquals(409, e.status());
		assertEquals("sign.not_draft", e.code());
		assertEquals("req_9", e.requestId());

		api.on("POST /v1/sign/envelopes", Answer.json(422,
				"{\"error\":{\"code\":\"validation\",\"message\":\"invalid\",\"issues\":[{\"path\":\"$.recipients\","
						+ "\"message\":\"required\"}]},\"requestId\":\"req_10\"}"));
		ValidationException invalid = assertThrows(ValidationException.class,
				() -> client.sign().create(new byte[] {1}, "a.pdf", new SignEnvelopeCreate().title("A")));
		assertEquals(List.of(new Issue("$.recipients", "required")), invalid.issues());
	}

	@Test
	void recognizesTheWebhookEventsOfSign() throws Exception {
		String secret = "whsec_test";
		long now = 1_764_000_000L;
		String body = "{\"id\":\"evt_1\",\"type\":\"envelope.completed\",\"createdAt\":\"2026-11-28T10:00:00.000Z\","
				+ "\"organizationId\":\"org_1\",\"data\":{\"envelopeId\":\"env_1\",\"title\":\"Contract\","
				+ "\"status\":\"completed\",\"finalSha256\":\"f\",\"proofSha256\":\"p\"}}";
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
		String v1 = HexFormat.of().formatHex(mac.doFinal((now + "." + body).getBytes(StandardCharsets.UTF_8)));
		WebhookEvent event = Webhooks.verify(
				secret, "t=" + now + ",v1=" + v1, body, Duration.ofMinutes(5), Instant.ofEpochSecond(now));
		assertTrue(event.isSignEvent());
		SignWebhookData data = event.signData();
		assertEquals("env_1", data.envelopeId());
		assertEquals("completed", data.status());
		assertEquals("f", data.finalSha256());
		assertEquals("p", data.proofSha256());
		assertNull(data.recipientId());

		WebhookEvent job = new WebhookEvent("evt_2", "job.completed", null, "org_1", Map.of("jobId", "job_1"));
		assertFalse(job.isSignEvent());
		assertThrows(IllegalStateException.class, job::signData);
	}
}
