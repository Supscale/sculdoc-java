package com.sculdoc.client;

import static com.sculdoc.client.SculdocClient.call;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sculdoc.client.generated.ApiClient;
import com.sculdoc.client.generated.api.SignApi;
import com.sculdoc.client.generated.api.SignPublicDocumentsApi;
import com.sculdoc.client.generated.api.SignRecipientsApi;
import com.sculdoc.client.generated.model.ListSignEnvelopes200Response;
import com.sculdoc.client.generated.model.ReassignSignRecipientRequest;
import com.sculdoc.client.generated.model.RemindSignEnvelope200Response;
import com.sculdoc.client.generated.model.SignEnvelope;
import com.sculdoc.client.generated.model.SignEnvelopeCreate;
import com.sculdoc.client.generated.model.SignEnvelopeDetail;
import com.sculdoc.client.generated.model.SignEnvelopePlaced;
import com.sculdoc.client.generated.model.SignEnvelopeUpdate;
import com.sculdoc.client.generated.model.SignEnvelopeStatus;
import com.sculdoc.client.generated.model.SignFieldsUpdate;
import com.sculdoc.client.generated.model.SignGuide;
import com.sculdoc.client.generated.model.SignOverview;
import com.sculdoc.client.generated.model.SignRecipientInput;
import com.sculdoc.client.generated.model.SignRecipientUrl;
import com.sculdoc.client.generated.model.SignVerification;
import com.sculdoc.client.generated.model.SignVerifyRecord;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Sculdoc Sign, from {@link SculdocClient#sign()}: any PDF (or a render of the organization) sent to recipients who
 * sign it through the link e-mailed to them; the last signature seals the final document with its evidence file
 * (webhook events {@code envelope.*} and {@code recipient.*}, see {@link WebhookEvent#isSignEvent()}). The calls need
 * an API key with {@code sign} access; {@link #guide()}, {@link #verify(byte[], String)} and
 * {@link #verifyDigest(String, String)} are public.
 *
 * <p>The options of an envelope are the generated {@link SignEnvelopeCreate} and {@link SignRecipientInput}. What is
 * left unset is not sent and the API applies its defaults: parallel order, French, 30 days, reminders on days 2 and 5,
 * a page of signatures for the signers no field places, the {@code simple} preset (the link e-mailed), the documents
 * kept. The generated models start with empty lists, so an empty list is not sent either: give {@link #none()} for an
 * empty list that means something ({@code reminderDays}: no reminder; {@code verifications}: no verification, the
 * sender hands the link over).
 *
 * <p>Errors are the typed errors of the client with a {@code sign.*} code, e.g. {@link ConflictException}
 * {@code sign.not_draft} when sending an envelope already sent, {@link ValidationException}
 * {@code sign.level_below_minimum}.
 */
public final class Sign {
	private static final String API_KEY_HEADER = "x-api-key";
	private static final SecureRandom RANDOM = new SecureRandom();
	// the empty list sent as such (see none()); compared by identity
	private static final List<Object> NONE = Collections.unmodifiableList(new ArrayList<>());

	private final HttpClient http;
	private final String base; // https://…/v1
	private final String apiKey;
	private final Duration timeout;
	private final ObjectMapper mapper;
	private final ApiClient apiClient;

	Sign(HttpClient http, String base, String apiKey, Duration timeout, ObjectMapper mapper, ApiClient apiClient) {
		this.http = http;
		this.base = base;
		this.apiKey = apiKey;
		this.timeout = timeout;
		this.mapper = mapper;
		this.apiClient = apiClient;
	}

	/**
	 * An empty list sent as such: {@code reminderDays(Sign.none())} sends no reminder,
	 * {@code verifications(Sign.none())} makes no verification (the sender hands the link over, e.g. with
	 * {@link #signingUrl(String, String)}). Any other empty list is left out, as the generated models start with one.
	 *
	 * @param <T> type of the elements
	 * @return the empty list sent as such (immutable)
	 */
	@SuppressWarnings("unchecked") // an immutable empty list holds no element of any type
	public static <T> List<T> none() {
		return (List<T>) NONE;
	}

	// ---- envelopes -------------------------------------------------------------------------------------------------

	/**
	 * Creates an envelope from a PDF (25 MB at most, uploaded as multipart); a draft unless {@code send(true)}. The
	 * anchors of its text ({@code {{sign:client}}}, {@code {{sign:client:initials}}}) place the fields of each
	 * recipient by its {@code key}.
	 *
	 * @param pdf the PDF
	 * @param fileName name of the file, e.g. {@code agreement.pdf}
	 * @param options title, recipients, fields and terms of the envelope ({@code renderId} and {@code document} are
	 *     ignored)
	 * @return the envelope, its fields and what was read of its document
	 */
	public SignEnvelopePlaced create(byte[] pdf, String fileName, SignEnvelopeCreate options) {
		ObjectNode envelope = envelopeJson(options);
		String json;
		try {
			json = mapper.writeValueAsString(envelope);
		} catch (IOException e) {
			throw new SculdocException("envelope not serializable: " + e.getMessage(), e);
		}
		return multipart("/sign/envelopes", Map.of("envelope", json), pdf, fileName, SignEnvelopePlaced.class);
	}

	/**
	 * Creates an envelope from the stored PDF of a render of the organization, sent for signature as it is (a page of
	 * signatures is added for the signers no field places).
	 *
	 * @param renderId id of the render
	 * @param options title, recipients, fields and terms of the envelope ({@code document} is ignored)
	 * @return the envelope, its fields and what was read of its document
	 */
	public SignEnvelopePlaced fromRender(String renderId, SignEnvelopeCreate options) {
		ObjectNode body = envelopeJson(options);
		body.put("renderId", Objects.requireNonNull(renderId, "renderId"));
		return json("POST", "/sign/envelopes", body, SignEnvelopePlaced.class);
	}

	/**
	 * An envelope with its fields, what was read of its document, its chained journal and the check of its chain.
	 *
	 * @param id id of the envelope
	 * @return the envelope
	 */
	public SignEnvelopeDetail get(String id) {
		return call(() -> new SignApi(apiClient).getSignEnvelope(id));
	}

	/**
	 * The first page of the envelopes of the organization, newest first.
	 *
	 * @return the page: {@code getItems()} and {@code getNextCursor()} (null on the last page)
	 */
	public ListSignEnvelopes200Response list() {
		return list(null, null, null, null, null, null);
	}

	/**
	 * The envelopes of the organization, newest first, one page at a time; null arguments are not sent.
	 *
	 * @param status state of the envelopes, or null for all
	 * @param q title, or name or e-mail address of a recipient, or null
	 * @param from first day of creation (UTC), or null
	 * @param to last day of creation (UTC), or null
	 * @param limit page size, or null
	 * @param cursor {@code nextCursor} of the previous page, or null for the first page
	 * @return the page: {@code getItems()} and {@code getNextCursor()} (null on the last page)
	 */
	public ListSignEnvelopes200Response list(
			SignEnvelopeStatus status, String q, LocalDate from, LocalDate to, Integer limit, String cursor) {
		return call(() -> new SignApi(apiClient).listSignEnvelopes(status, q, from, to, limit, cursor));
	}

	/**
	 * Sends a draft: the recipients are invited (all at once, or the first group of a sequential envelope).
	 *
	 * @param id id of the envelope
	 * @return the envelope
	 * @throws ConflictException the envelope is not a draft ({@code sign.not_draft})
	 */
	public SignEnvelope send(String id) {
		return call(() -> new SignApi(apiClient).sendSignEnvelope(id));
	}

	/**
	 * Changes a draft before it is sent: its terms and, when given, the whole list of its recipients (a recipient
	 * kept by its id keeps its fields). A sent envelope never changes ({@code sign.not_draft}).
	 *
	 * @param id id of the envelope
	 * @param body the terms changed; the others stay as they are
	 * @return the envelope and its fields
	 */
	public SignEnvelopePlaced update(String id, SignEnvelopeUpdate body) {
		return call(() -> new SignApi(apiClient).updateSignEnvelope(id, body));
	}

	/**
	 * Places the fields of a draft by hand (they replace all its fields): rectangles in points from the bottom left,
	 * or signature fields of the PDF by name.
	 *
	 * @param id id of the envelope
	 * @param body the fields, and optionally the page of signatures
	 * @return the envelope and its fields
	 */
	public SignEnvelopePlaced setFields(String id, SignFieldsUpdate body) {
		return call(() -> new SignApi(apiClient).setSignEnvelopeFields(id, body));
	}

	/**
	 * A page of the original document as a PNG image 1000 pixels wide.
	 *
	 * @param id id of the envelope
	 * @param page number of the page, from 0
	 * @return the PNG image
	 */
	public byte[] page(String id, int page) {
		return page(id, page, 1000);
	}

	/**
	 * A page of the original document as a PNG image.
	 *
	 * @param id id of the envelope
	 * @param page number of the page, from 0
	 * @param width width of the image: 600, 1000 or 1600 pixels
	 * @return the PNG image
	 */
	public byte[] page(String id, int page, int width) {
		return bytes(envelopePath(id) + "/pages/" + page + "?width=" + width, "image/png");
	}

	/**
	 * Reminds every recipient awaited (a new link each); besides, the API reminds them on the days of
	 * {@code reminderDays}.
	 *
	 * @param id id of the envelope
	 * @return the number of recipients reminded: {@code getReminded()}
	 */
	public RemindSignEnvelope200Response remind(String id) {
		return remind(id, null);
	}

	/**
	 * Reminds some recipients awaited (a new link each).
	 *
	 * @param id id of the envelope
	 * @param recipientIds ids of the recipients to remind, or null for every recipient awaited
	 * @return the number of recipients reminded: {@code getReminded()}
	 */
	public RemindSignEnvelope200Response remind(String id, List<String> recipientIds) {
		ObjectNode body = null;
		if (recipientIds != null) {
			body = mapper.createObjectNode();
			ArrayNode ids = body.putArray("recipientIds");
			recipientIds.forEach(ids::add);
		}
		return json("POST", envelopePath(id) + "/remind", body, RemindSignEnvelope200Response.class);
	}

	/**
	 * Corrects the address of a recipient who has not signed: a new link, the former one revoked.
	 *
	 * @param id id of the envelope
	 * @param recipientId id of the recipient
	 * @param email the new e-mail address
	 * @return the envelope
	 */
	public SignEnvelope reassign(String id, String recipientId, String email) {
		return reassign(id, recipientId, email, null);
	}

	/**
	 * Corrects the address and the name of a recipient who has not signed: a new link, the former one revoked.
	 *
	 * @param id id of the envelope
	 * @param recipientId id of the recipient
	 * @param email the new e-mail address
	 * @param name the new name, or null to keep it
	 * @return the envelope
	 */
	public SignEnvelope reassign(String id, String recipientId, String email, String name) {
		ReassignSignRecipientRequest body = new ReassignSignRecipientRequest().email(email).name(name);
		return call(() -> new SignApi(apiClient).reassignSignRecipient(id, recipientId, body));
	}

	/**
	 * Unblocks a recipient blocked by wrong one-time codes (their number checked with them): the wrong codes before no
	 * longer count.
	 *
	 * @param id id of the envelope
	 * @param recipientId id of the recipient
	 * @return the envelope
	 * @throws ConflictException the recipient is not blocked ({@code sign.otp_not_blocked})
	 */
	public SignEnvelope unblockOtp(String id, String recipientId) {
		return call(() -> new SignApi(apiClient).unblockSignRecipientOtp(id, recipientId));
	}

	/**
	 * A new draft with the document, the terms and the recipients of an envelope.
	 *
	 * @param id id of the envelope
	 * @return the new draft
	 */
	public SignEnvelope duplicate(String id) {
		return call(() -> new SignApi(apiClient).duplicateSignEnvelope(id));
	}

	/**
	 * The envelopes of the organization at a glance: drafts, awaiting signatures, closed this month.
	 *
	 * @return the overview
	 */
	public SignOverview overview() {
		return call(() -> new SignApi(apiClient).getSignOverview());
	}

	/**
	 * A signing URL (one hour) for a recipient your application identified itself: open it in a new window or a web
	 * view (the page refuses to be framed); the evidence file says so ({@code sender-app}).
	 *
	 * @param id id of the envelope
	 * @param recipientId id of the recipient
	 * @return the URL and its expiry: {@code getUrl()}, {@code getExpiresAt()}
	 */
	public SignRecipientUrl signingUrl(String id, String recipientId) {
		return call(() -> new SignApi(apiClient).createSignRecipientUrl(id, recipientId));
	}

	/**
	 * Cancels an envelope, without a reason.
	 *
	 * @param id id of the envelope
	 * @return the envelope
	 */
	public SignEnvelope cancel(String id) {
		return cancel(id, null);
	}

	/**
	 * Cancels an envelope: the links of its recipients are revoked.
	 *
	 * @param id id of the envelope
	 * @param reason the reason, told to the recipients, or null
	 * @return the envelope
	 */
	public SignEnvelope cancel(String id, String reason) {
		ObjectNode body = mapper.createObjectNode();
		if (reason == null) body.putNull("reason");
		else body.put("reason", reason);
		return json("POST", envelopePath(id) + "/cancel", body, SignEnvelope.class);
	}

	/**
	 * Deletes a draft only: a sent envelope is kept (cancel it).
	 *
	 * @param id id of the envelope
	 */
	public void delete(String id) {
		call(() -> {
			new SignApi(apiClient).deleteSignEnvelope(id);
			return null;
		});
	}

	// ---- documents -------------------------------------------------------------------------------------------------

	/**
	 * The final PDF of a completed envelope: sealed, its evidence file attached.
	 *
	 * @param id id of the envelope
	 * @return the PDF
	 */
	public byte[] document(String id) {
		return document(id, "final");
	}

	/**
	 * A PDF of an envelope.
	 *
	 * @param id id of the envelope
	 * @param version {@code final} (sealed, evidence file attached) once completed, {@code current} (as it stands, with
	 *     the signatures applied so far), {@code prepared} (the document the recipients sign: page of signatures added,
	 *     anchors masked) or {@code original}
	 * @return the PDF
	 */
	public byte[] document(String id, String version) {
		return bytes(envelopePath(id) + "/document?version=" + ApiClient.urlEncode(version), "application/pdf");
	}

	/**
	 * The evidence file of a closed envelope (PDF).
	 *
	 * @param id id of the envelope
	 * @return the PDF
	 */
	public byte[] proof(String id) {
		return bytes(envelopePath(id) + "/proof", "application/pdf");
	}

	/**
	 * The image of the signature a recipient drew, typed or imported, once they signed.
	 *
	 * @param id id of the envelope
	 * @param recipientId id of the recipient
	 * @return the PNG image
	 */
	public byte[] appearance(String id, String recipientId) {
		return bytes(envelopePath(id) + "/recipients/" + ApiClient.urlEncode(recipientId) + "/appearance", "image/png");
	}

	/**
	 * The guide of the levels (public): each {@code documentType} with its recommended and minimum levels. An envelope
	 * under the minimum of its type is refused unless {@code levelAcknowledged(true)}.
	 *
	 * @return the guide
	 */
	public SignGuide guide() {
		return call(() -> new SignPublicDocumentsApi(apiClient).getSignGuide());
	}

	// ---- verification ----------------------------------------------------------------------------------------------

	/**
	 * {@link #verify(byte[], String)} with the file name {@code document.pdf}.
	 *
	 * @param pdf the PDF
	 * @return the signatures, the verdict and the envelope the document belongs to
	 */
	public SignVerification verify(byte[] pdf) {
		return verify(pdf, "document.pdf");
	}

	/**
	 * Public verification of a signed PDF (read in memory, never stored; anyone may call it): each signature, the
	 * verdict ({@code valid}, {@code modified}, {@code invalid}, {@code unsigned}) and the envelope of Sculdoc Sign it
	 * belongs to ({@code getRecord()}).
	 *
	 * @param pdf the PDF
	 * @param fileName name of the file
	 * @return the signatures, the verdict and the envelope the document belongs to
	 */
	public SignVerification verify(byte[] pdf, String fileName) {
		return multipart("/sign/public/verify", Map.of(), pdf, fileName, SignVerification.class);
	}

	/**
	 * Whether an envelope recorded a document of this SHA-256 digest ({@code getRecord()}), without sending the PDF.
	 *
	 * @param envelopeId id of the envelope
	 * @param sha256 SHA-256 digest of the document, in hexadecimal
	 * @return the record of the envelope, if it holds that document
	 */
	public SignVerification verifyDigest(String envelopeId, String sha256) {
		SignVerifyRecord body = new SignVerifyRecord().envelopeId(envelopeId).sha256(sha256);
		return call(() -> new SignRecipientsApi(apiClient).verifySignedDocument(body));
	}

	// ---- HTTP ------------------------------------------------------------------------------------------------------

	private static String envelopePath(String id) {
		return "/sign/envelopes/" + ApiClient.urlEncode(Objects.requireNonNull(id, "id"));
	}

	/**
	 * The JSON of the options: without what was left unset, the values the generated model initializes (the defaults
	 * of the API) and the empty lists other than {@link #none()}; never {@code renderId} or {@code document}.
	 */
	private ObjectNode envelopeJson(SignEnvelopeCreate o) {
		Objects.requireNonNull(o, "options");
		ObjectNode n = mapper.valueToTree(o);
		n.remove(List.of("renderId", "document"));
		removeIf(n, "signingOrder", "parallel");
		removeIf(n, "locale", "fr");
		removeIf(n, "signaturePage", "auto");
		if (n.path("expiresInDays").isInt() && n.get("expiresInDays").intValue() == 30) n.remove("expiresInDays");
		removeIf(n, "levelAcknowledged", false);
		removeIf(n, "keepDocuments", true);
		removeIf(n, "send", false);
		if (unsentEmpty(o.getReminderDays())) n.remove("reminderDays");
		if (unsentEmpty(o.getFields())) n.remove("fields");
		List<SignRecipientInput> recipients = o.getRecipients();
		if (recipients != null && n.get("recipients") instanceof ArrayNode array) {
			for (int i = 0; i < recipients.size() && i < array.size(); i++) {
				SignRecipientInput r = recipients.get(i);
				if (r != null && unsentEmpty(r.getVerifications()) && array.get(i) instanceof ObjectNode recipient)
					recipient.remove("verifications");
			}
		}
		return n;
	}

	private static boolean unsentEmpty(List<?> list) {
		return list != null && list.isEmpty() && list != NONE;
	}

	private static void removeIf(ObjectNode n, String field, String value) {
		JsonNode v = n.get(field);
		if (v != null && v.isTextual() && v.textValue().equals(value)) n.remove(field);
	}

	private static void removeIf(ObjectNode n, String field, boolean value) {
		JsonNode v = n.get(field);
		if (v != null && v.isBoolean() && v.booleanValue() == value) n.remove(field);
	}

	private <T> T json(String method, String path, JsonNode body, Class<T> type) {
		byte[] bytes;
		try {
			bytes = body == null ? null : mapper.writeValueAsBytes(body);
		} catch (IOException e) {
			throw new SculdocException("request not serializable: " + e.getMessage(), e);
		}
		return parse(exchange(method, path, body == null ? null : "application/json", bytes, "application/json"), type);
	}

	/**
	 * A multipart/form-data request built by hand (no dependency): the text fields, then the PDF as the file part
	 * {@code document}.
	 */
	private <T> T multipart(String path, Map<String, String> fields, byte[] pdf, String fileName, Class<T> type) {
		Objects.requireNonNull(pdf, "pdf");
		Objects.requireNonNull(fileName, "fileName");
		byte[] random = new byte[16];
		RANDOM.nextBytes(random);
		String boundary = "----sculdoc-" + HexFormat.of().formatHex(random);
		ByteArrayOutputStream out = new ByteArrayOutputStream(pdf.length + 1024);
		for (Map.Entry<String, String> f : fields.entrySet()) {
			write(out, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + quote(f.getKey())
					+ "\"\r\n\r\n");
			write(out, f.getValue());
			write(out, "\r\n");
		}
		write(out, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"document\"; filename=\""
				+ quote(fileName) + "\"\r\nContent-Type: application/pdf\r\n\r\n");
		out.writeBytes(pdf);
		write(out, "\r\n--" + boundary + "--\r\n");
		String contentType = "multipart/form-data; boundary=" + boundary;
		return parse(exchange("POST", path, contentType, out.toByteArray(), "application/json"), type);
	}

	private static void write(ByteArrayOutputStream out, String s) {
		out.writeBytes(s.getBytes(StandardCharsets.UTF_8));
	}

	// the escaping of names in a multipart header, as browsers do it
	private static String quote(String s) {
		return s.replace("\"", "%22").replace("\r", "%0D").replace("\n", "%0A");
	}

	private <T> T parse(byte[] body, Class<T> type) {
		try {
			return mapper.readValue(body, type);
		} catch (IOException e) {
			throw new SculdocException("unexpected answer of the API: " + e.getMessage(), e);
		}
	}

	private byte[] bytes(String path, String accept) {
		return exchange("GET", path, null, null, accept);
	}

	/** One request with the API key; the body of a 2xx answer, else the typed error. */
	private byte[] exchange(String method, String path, String contentType, byte[] body, String accept) {
		HttpRequest.Builder r = HttpRequest.newBuilder(URI.create(base + path))
				.timeout(timeout)
				.header(API_KEY_HEADER, apiKey)
				.header("Accept", accept)
				.method(method, body == null
						? HttpRequest.BodyPublishers.noBody()
						: HttpRequest.BodyPublishers.ofByteArray(body));
		if (contentType != null) r.header("Content-Type", contentType);
		try {
			HttpResponse<InputStream> res = http.send(r.build(), HttpResponse.BodyHandlers.ofInputStream());
			byte[] bytes;
			try (InputStream in = ApiClient.getResponseBody(res)) {
				bytes = in == null ? new byte[0] : in.readAllBytes();
			}
			if (res.statusCode() / 100 != 2) {
				String text = new String(bytes, StandardCharsets.UTF_8);
				throw SculdocApiException.of(res.statusCode(), res.headers(), text);
			}
			return bytes;
		} catch (IOException e) {
			throw new SculdocException(method + " " + path + " failed: " + e.getMessage(), e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new SculdocException(method + " " + path + " interrupted", e);
		}
	}
}
