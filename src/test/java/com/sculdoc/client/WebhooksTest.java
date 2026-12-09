package com.sculdoc.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class WebhooksTest {
	// same vector in the four clients
	private static final String SECRET = "whsec_test";
	private static final String BODY = "{\"id\":\"evt_01\",\"type\":\"job.completed\",\"createdAt\":\"2026-10-04T12:00:00.000Z\",\"organizationId\":\"org_01\",\"data\":{\"jobId\":\"job_01\",\"status\":\"succeeded\"}}";
	private static final String HEADER = "t=1791115200,v1=7821363be60f94fbf29213bc52d0edcf9bd23b9b45f7f0a2b50d2200afc0b8de";
	private static final Instant SENT = Instant.ofEpochSecond(1791115200);

	@Test
	void acceptsAValidDelivery() {
		WebhookEvent e = Webhooks.verify(SECRET, HEADER, BODY, Duration.ofMinutes(5), SENT.plusSeconds(60));
		assertEquals("evt_01", e.id());
		assertEquals("job.completed", e.type());
		assertEquals("org_01", e.organizationId());
		assertEquals("job_01", e.data().get("jobId"));
		assertEquals(Instant.parse("2026-10-04T12:00:00Z"), e.createdAt().toInstant());
	}

	@Test
	void refusesATamperedBodyAnOtherSecretOrAnOldTimestamp() {
		assertThrows(WebhookSignatureException.class,
				() -> Webhooks.verify(SECRET, HEADER, BODY.replace("job_01", "job_02"), Duration.ofMinutes(5), SENT));
		assertThrows(WebhookSignatureException.class,
				() -> Webhooks.verify("whsec_other", HEADER, BODY, Duration.ofMinutes(5), SENT));
		assertThrows(WebhookSignatureException.class,
				() -> Webhooks.verify(SECRET, HEADER, BODY, Duration.ofMinutes(5), SENT.plusSeconds(301)));
		assertThrows(WebhookSignatureException.class, () -> Webhooks.verify(SECRET, "v1=abc", BODY));
		assertThrows(WebhookSignatureException.class, () -> Webhooks.verify(SECRET, null, BODY));
	}
}
