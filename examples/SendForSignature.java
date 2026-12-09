// Tour of Sculdoc Sign against a Sculdoc API: render a document and send it for signature by its render id, upload a
// PDF whose anchors place the fields, send it, hand a signing URL to a recipient, verify a PDF, then cancel both
// envelopes and handle a typed error. Two keys: one of access `render` renders, one of access `sign` sends.
//
//   SCULDOC_API_KEY   API key of access `render` (or `publish`) of the organization (required)
//   SCULDOC_SIGN_KEY  API key of access `sign` of the same organization (required)
//   SCULDOC_URL       origin of the API (default https://sculdoc.com)
//   SCULDOC_TEMPLATE  slug of a published template (default certificate)
//   SCULDOC_VERSION   version number to pin (default 1)
//   SCULDOC_DATA      JSON file with data following the contract of that version (required)
//   SCULDOC_SIGN_PDF  PDF with the anchors {{sign:client}} and {{sign:provider}} (required:
//                     examples/sign/service-agreement.pdf of the repository)
//
//   ./mvnw -q -B package -DskipTests dependency:build-classpath -Dmdep.outputFile=target/classpath.txt
//   java -cp "target/classes:$(cat target/classpath.txt)" examples/SendForSignature.java
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sculdoc.client.ConflictException;
import com.sculdoc.client.RenderOptions;
import com.sculdoc.client.RenderedPdf;
import com.sculdoc.client.SculdocClient;
import com.sculdoc.client.generated.model.SignEnvelope;
import com.sculdoc.client.generated.model.SignEnvelopeCreate;
import com.sculdoc.client.generated.model.SignEnvelopeDetail;
import com.sculdoc.client.generated.model.SignEnvelopePlaced;
import com.sculdoc.client.generated.model.SignPreset;
import com.sculdoc.client.generated.model.SignRecipient;
import com.sculdoc.client.generated.model.SignRecipientInput;
import com.sculdoc.client.generated.model.SignRecipientUrl;
import com.sculdoc.client.generated.model.SignVerification;
import com.sculdoc.client.generated.model.SignVerificationKind;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

public class SendForSignature {
	private static String env(String name, String fallback) {
		String value = System.getenv(name);
		if (value != null && !value.isEmpty()) return value;
		if (fallback == null) throw new IllegalStateException(name + " is required");
		return fallback;
	}

	public static void main(String[] args) throws Exception {
		String baseUrl = env("SCULDOC_URL", "https://sculdoc.com");
		// #region sample
		// one key renders, the other sends for signature
		SculdocClient renderer = SculdocClient.builder().baseUrl(baseUrl).apiKey(env("SCULDOC_API_KEY", null)).build();
		SculdocClient sculdoc = SculdocClient.builder().baseUrl(baseUrl).apiKey(env("SCULDOC_SIGN_KEY", null)).build();
		// #endregion

		// 1. Generate, then have it signed: the stored PDF of a render is sent as it is (a page of signatures is added
		//    for the signer no field places); the `simple` preset verifies the signer by the link e-mailed to them
		String template = env("SCULDOC_TEMPLATE", "certificate");
		int version = Integer.parseInt(env("SCULDOC_VERSION", "1"));
		Object data = new ObjectMapper().readValue(Path.of(env("SCULDOC_DATA", null)).toFile(), Object.class);
		// #region sample
		RenderedPdf rendered = renderer.render(template, version, data, new RenderOptions());
		SignEnvelopePlaced fromRender = sculdoc.sign().fromRender(rendered.renderId(), new SignEnvelopeCreate()
				.title(template + " v" + version)
				.recipients(List.of(new SignRecipientInput()
						.key("client").name("Ada Example").email("ada@example.com").preset(SignPreset.SIMPLE)))
				.send(true));
		// #endregion
		rendered.bytes();
		rendered.close();
		System.out.println("envelope " + fromRender.getId() + " (render " + rendered.renderId() + "): "
				+ fromRender.getStatus());

		// 2. Upload a PDF: its anchors place the fields of each recipient by its key; the client also confirms a code
		//    e-mailed to them, and only the evidence is kept once the envelope is closed (`keepDocuments(false)`)
		byte[] pdf = Files.readAllBytes(Path.of(env("SCULDOC_SIGN_PDF", null)));
		SignEnvelopePlaced draft = sculdoc.sign().create(pdf, "service-agreement.pdf", new SignEnvelopeCreate()
				.title("Service agreement")
				.documentType(SignEnvelopeCreate.DocumentTypeEnum.SERVICE_AGREEMENT)
				.recipients(List.of(
						new SignRecipientInput().key("client").name("Ada Example").email("ada@example.com")
								.verifications(
										List.of(SignVerificationKind.EMAIL_LINK, SignVerificationKind.EMAIL_CODE)),
						new SignRecipientInput().key("provider").name("Grace Example").email("grace@example.com")
								.preset(SignPreset.SIMPLE)))
				.keepDocuments(false));
		for (SignRecipient r : draft.getRecipients()) {
			String fields = draft.getFields().stream()
					.filter(f -> r.getId().equals(f.getRecipientId()))
					.map(f -> f.getType() + " (" + f.getSource() + ")")
					.collect(Collectors.joining(", "));
			String verifications =
					r.getVerifications().stream().map(SignVerificationKind::toString).collect(Collectors.joining("+"));
			System.out.println("  " + r.getKey() + ": level " + r.getLevel() + ", " + verifications + ", fields "
					+ fields);
		}

		// 3. Send the draft, then hand a signing URL (one hour) to a recipient your application identified itself
		SignEnvelope sent = sculdoc.sign().send(draft.getId());
		SignRecipient provider = sent.getRecipients().stream()
				.filter(r -> "provider".equals(r.getKey()))
				.findFirst()
				.orElseThrow(() -> new IllegalStateException("no provider in the envelope"));
		SignRecipientUrl link = sculdoc.sign().signingUrl(sent.getId(), provider.getId());
		System.out.println("envelope " + sent.getId() + ": " + sent.getStatus() + ", signing URL of "
				+ provider.getName() + " until " + link.getExpiresAt());
		SignEnvelopeDetail detail = sculdoc.sign().get(sent.getId());
		System.out.println("journal: " + detail.getEvents().size() + " event(s), chain "
				+ (Boolean.TRUE.equals(detail.getChain().getValid()) ? "valid" : "BROKEN"));

		// 4. Public verification of a PDF (anyone may call it): the document to sign carries no signature yet
		byte[] prepared = sculdoc.sign().document(sent.getId(), "prepared");
		SignVerification verification = sculdoc.sign().verify(prepared, "service-agreement.pdf");
		System.out.println("verification of the document to sign: " + verification.getVerdict());

		// 5. Cancel both envelopes; a canceled envelope cannot be sent again: a ConflictException with its stable code
		for (String id : List.of(fromRender.getId(), sent.getId())) sculdoc.sign().cancel(id, "Example");
		try {
			sculdoc.sign().send(sent.getId());
			throw new IllegalStateException("a canceled envelope should not be sent");
		} catch (ConflictException e) {
			System.out.println("refused as expected: " + e.status() + " " + e.code() + ", request " + e.requestId());
		}
	}
}
