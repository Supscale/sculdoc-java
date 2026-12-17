<picture>
	<source media="(prefers-color-scheme: light)" srcset="https://raw.githubusercontent.com/Supscale/sculdoc-java/main/.github/assets/banner-light.png">
	<img alt="Sculdoc Java SDK: PDF documents, exact at every render" src="https://raw.githubusercontent.com/Supscale/sculdoc-java/main/.github/assets/banner-dark.png">
</picture>

# Sculdoc Java SDK

[![Maven Central](https://img.shields.io/maven-central/v/com.sculdoc/sculdoc-client)](https://central.sonatype.com/artifact/com.sculdoc/sculdoc-client)
![Java](https://img.shields.io/badge/java-17%2B-blue)
[![License: Apache-2.0](https://img.shields.io/badge/license-Apache--2.0-blue)](https://github.com/Supscale/sculdoc-java/blob/main/LICENSE)
[![Docs](https://img.shields.io/badge/docs-sculdoc.com-7c3aed)](https://sculdoc.com/en/docs/integration)

The official Java client of the [Sculdoc](https://sculdoc.com) API: generate PDF documents from versioned templates,
one at a time or in batches, check data against the contract of a template version, send any PDF for signature with
Sculdoc Sign, and verify webhooks.

- **Streamed synchronous renders** and **asynchronous jobs** (batches as a ZIP archive or a merged PDF), polled with
  exponential backoff.
- **Typed errors**: unchecked exceptions, one class per HTTP status, each carrying the stable machine `code` of the
  API.
- **Data contracts**: validate data against a pinned template version, read its JSON Schema.
- **Webhook verification**: HMAC-SHA256, constant-time comparison, replay window.
- **Sculdoc Sign**: send a render or any PDF for signature (anchors, verifications, presets), follow, remind, cancel,
  download the signed document and its evidence file, verify a signed PDF.
- Java 17+, built on `java.net.http.HttpClient` and Jackson; models generated from the OpenAPI document of the API.

## Why Sculdoc

- **Exact at every render.** The same template version and the same data give the same PDF, today and in ten years:
  the layout engine, the fonts and the assets are frozen with each version.
- **Versioned templates.** Every publication is an immutable version with its changelog. Your code pins the version it
  was tested with, and the data it sends is checked against the contract of that version (a JSON Schema).
- **Compliant documents.** PDF/A-2b for archiving, PDF/UA-1 for accessibility, Factur-X invoices, and an advanced
  electronic seal with a time stamp.
- **Sculdoc Sign.** Send any PDF for electronic signature, choose how each signer is verified, and keep the signed
  document with its evidence file.

Templates are designed in the Sculdoc editor (or written as code with the
[CLI](https://github.com/Supscale/sculdoc-cli)); this client renders them from your application.

## Contents

- [Why Sculdoc](#why-sculdoc)
- [Installation](#installation)
- [Quick start](#quick-start)
- [Authentication](#authentication)
- [Synchronous renders](#synchronous-renders)
- [Jobs and batches](#jobs-and-batches)
- [Retention](#retention)
- [Data contracts](#data-contracts)
- [Errors](#errors)
- [Retries and idempotency](#retries-and-idempotency)
- [Pagination](#pagination)
- [Webhooks](#webhooks)
- [Sculdoc Sign](#sculdoc-sign)
- [Other operations](#other-operations)
- [Reference](#reference)
- [Example](#example)
- [Versioning](#versioning)
- [Support](#support)
- [Security](#security)
- [License](#license)

## Installation

The client is published on Maven Central, with its sources and Javadoc. Maven:

```xml
<dependency>
	<groupId>com.sculdoc</groupId>
	<artifactId>sculdoc-client</artifactId>
	<version>0.6.0</version>
</dependency>
```

Gradle:

```kotlin
implementation("com.sculdoc:sculdoc-client:0.6.0")
```

It requires Java 17 or later, and depends on `jackson-databind`, `jackson-datatype-jsr310` and
`jakarta.annotation-api`.

## Quick start

```java
import com.sculdoc.client.*;
import java.nio.file.Path;
import java.util.Map;

SculdocClient sculdoc = SculdocClient.builder()
	.baseUrl("https://sculdoc.com")
	.apiKey(System.getenv("SCULDOC_API_KEY"))
	.build();

try (RenderedPdf pdf = sculdoc.render("invoice", 3, Map.of("number", "INV-0042"), new RenderOptions())) {
	pdf.writeTo(Path.of("invoice.pdf"));
	System.out.println("render " + pdf.renderId() + ": " + pdf.pages() + " page(s), sha256 " + pdf.sha256());
}
```

## Authentication

Every call is authenticated with an **API key of your organization**, sent in the `x-api-key` header. Create keys in
the Sculdoc dashboard (Settings → API keys) and keep them out of your source code.

| Access | Allows |
|---|---|
| `render` | Read published templates and their contracts, render documents, run jobs, download documents |
| `publish` | Everything `render` allows, plus creating templates, saving drafts, uploading assets and fonts, publishing versions and importing PDFs |

A key can also be limited to a folder of templates and to a list of IP ranges. `baseUrl` is the origin of the API,
without the `/v1` prefix (the client adds it). A client is thread-safe: build it once and share it.

```java
SculdocClient sculdoc = SculdocClient.builder()
	.baseUrl("https://sculdoc.com")
	.apiKey(System.getenv("SCULDOC_API_KEY"))
	.timeout(Duration.ofSeconds(60))                                 // per request, 2 minutes by default
	.httpClient(HttpClient.newBuilder().proxy(proxy).build())        // optional: proxy, TLS, executor
	.onWarning(w -> log.warn("{}: {}", w.getCode(), w.getMessage())) // System.err by default
	.build();
```

## Synchronous renders

`render` returns a `RenderedPdf`: the PDF as a stream, with what the API reported about it. It holds an HTTP
connection: use it in a try-with-resources block and read the body once, with `writeTo(path)`, `bytes()` or
`body()` (an `InputStream`).

```java
RenderOptions options = new RenderOptions()
	.profile("archive") // standard (default), archive (PDF/A) or accessible (PDF/UA)
	.locale("en-GB")
	.withIdempotencyKey("certificate-CE-0042");
try (RenderedPdf pdf = sculdoc.render("certificate", 1, data, options)) {
	pdf.writeTo(Path.of("certificate.pdf"));
}
```

`data` is serialized by Jackson: a `Map`, an annotated class, or the types generated for a version by the Sculdoc CLI
(`sculdoc sdk generate --template certificate@1 --lang java --out sdk/`).

| Accessor | Description |
|---|---|
| `renderId()` | Id of the render and of the stored document: `getDocument(renderId)` returns a signed URL later |
| `retention()` | Retention applied to the document: `organization`, `legal`, `days`, `until_download` or `none` |
| `version()` | Version that was rendered |
| `pages()`, `sha256()` | Page count and SHA-256 digest of the PDF |
| `warnings()` | Warnings of the API (also passed to `onWarning`) |

**Pin the version in production.** A template version is immutable: a pinned caller always gets the same layout and
the same data contract. `latest` is accepted with the warning `version.latest`, and refused with
`422 version.unpinned` when your organization requires pinned versions.

`seal()` or `sealLevel("b-t" | "b-lta")` applies the advanced electronic seal of the organization (PAdES) when its
plan includes it. For a complete request, use `render(new RenderRequest()…, RequestOptions.idempotencyKey("…"))`.

## Jobs and batches

Large documents and batches go through asynchronous jobs. `runJob` submits a job and waits for it to end; the output
of a batch is a ZIP archive (`OutputEnum.ZIP`, the default), one merged PDF (`MERGED`) or separate documents only
(`SEPARATE`).

```java
JobRequest batch = new JobRequest()
	.template("certificate")
	.version(new ValidateRequestVersion(1))
	.items(List.of(
		new BatchItem().data(first).filename("CE-0042.pdf"),
		new BatchItem().data(second).filename("CE-0043.pdf")))
	.output(JobRequest.OutputEnum.ZIP);
JobAccepted accepted = sculdoc.submitJob(batch, RequestOptions.idempotencyKey("certificates-2026-11-18"));
Job job = sculdoc.waitForJob(accepted.getId(), new WaitOptions().timeout(Duration.ofMinutes(5)));
JobOutput archive = sculdoc.jobOutput(job.getId()); // getUrl(), getExpiresAt(), getContentType(), getSize()
```

- `submitJob` returns at once; `waitForJob(id, options)` polls with exponential backoff (500 ms, doubled up to 15 s,
  for 10 minutes at most by default) and returns the succeeded job, or throws `JobFailedException`
  (`job().getError()` tells why) or `JobTimeoutException` (the job goes on). `runJob(request)` does both.
- Rather than polling, set a `callbackUrl` on the request, or subscribe to the `job.completed` webhook.
- `jobItems(id, status, limit, cursor)` lists the documents of a batch, page by page.

## Retention

By default, a document is kept as long as the setting of your organization says. `RenderOptions` chooses otherwise
for one render, and `retention(new RetentionRequest()…)` for a full request or a job:

| Option | The PDF |
|---|---|
| `retentionDays(30)` | Kept that many days, at most what your plan keeps (`422 retention.exceeds_plan`) |
| `retentionUntilDownload()` | Deleted after its first download, 24 hours at the latest; a synchronous PDF response is that download |
| `retentionNone()` | Handed back in the response, never stored: synchronous renders only (`422 retention.async_none` for jobs) |

```java
try (RenderedPdf pdf = sculdoc.render("payslip", 2, data, new RenderOptions().retentionNone())) {
	pdf.writeTo(Path.of("payslip.pdf")); // pdf.retention() is "none": Sculdoc does not keep it
}
```

A document not kept throws `GoneException` with the code `document.not_retained` and its `render()`: on
`getDocument`, on the replay of the idempotency key of a render `none`, and after the single download of an
`until_download` document. Sculdoc always keeps the journal of the render, its manifest and the SHA-256 of the PDF. A
template under legal hold refuses any retention (`422 retention.legal_hold`), and an organization may disallow a
mode (`422 retention.mode_not_allowed`).

## Data contracts

Every published version has a data contract: a JSON Schema 2020-12 derived from the template. Data is validated
against it on every render; `validate` runs the same check without rendering.

```java
Validation report = sculdoc.validate("certificate", 1, data);
if (!report.getValid()) report.getIssues().forEach(i -> System.err.println(i.getPath() + ": " + i.getMessage()));

Map<String, Object> schema = sculdoc.schema("certificate", 1); // JSON Schema of the data
```

## Errors

Every non-2xx answer throws a subclass of `SculdocApiException` (unchecked). It carries the HTTP `status()`, the
stable machine `code()` (for example `data.invalid` or `quota.key_renders_per_minute`), an English message meant for
logs, the validation `issues()` (each with a JSON path such as `$.customer.name`) and the `requestId()` to quote to
support.

| Exception | Status | Typical codes |
|---|---|---|
| `BadRequestException` | 400 | `bad_request` (malformed body or parameters) |
| `AuthenticationException` | 401 | `unauthorized` (missing or revoked key) |
| `PermissionDeniedException` | 403 | `forbidden` (key access or folder scope), `api_key.ip_not_allowed`, `plan.feature_required` |
| `NotFoundException` | 404 | `not_found` (template, version, render or job unknown in the organization) |
| `ConflictException` | 409 | `idempotency.mismatch` (key reused with another request) |
| `GoneException` | 410 | `version.archived`, `document.expired` (deleted by the retention policy), `document.not_retained` (`render()` gives the render and its manifest) |
| `ValidationException` | 422 | `data.invalid` (data refused by the contract), `version.unpinned`, `render.limits` |
| `RateLimitException` | 429 | `quota.*`; `retryAfter()` gives the seconds to wait |
| `SculdocApiException` | other | `unavailable` (503: retry later) |

```java
try (RenderedPdf pdf = sculdoc.render("certificate", 1, data, new RenderOptions())) {
	pdf.writeTo(Path.of("certificate.pdf"));
} catch (ValidationException e) {
	e.issues().forEach(i -> System.err.println(i.path() + ": " + i.message()));
} catch (RateLimitException e) {
	System.err.println("rate limited: retry in " + e.retryAfter() + " s");
} catch (SculdocApiException e) {
	System.err.println(e.status() + " " + e.code() + " (request " + e.requestId() + ")");
}
```

`JobFailedException`, `JobTimeoutException` and `WebhookSignatureException` derive from `SculdocException`, the base
class of every exception thrown by the client (a transport failure is a plain `SculdocException`). The complete
catalogue of codes is in the [API reference](https://sculdoc.com/en/docs/api).

## Retries and idempotency

The client never retries on its own. Retry on `RateLimitException` (after `retryAfter()` seconds) and on `503
unavailable`; do not retry other 4xx errors. Send an idempotency key with renders and jobs: a replay within 24 hours
returns the first result instead of rendering again, and the same key with a different request is a
`ConflictException`.

```java
static <T> T withRetry(Supplier<T> call, int attempts) throws InterruptedException {
	for (int n = 1; ; n++) {
		try {
			return call.get();
		} catch (SculdocApiException e) {
			boolean retryable = e instanceof RateLimitException || e.status() == 503;
			if (!retryable || n == attempts) throw e;
			Integer after = e instanceof RateLimitException r ? r.retryAfter() : null;
			Thread.sleep(1000L * (after != null ? after : 1L << n));
		}
	}
}

JobAccepted job = withRetry(() -> sculdoc.submitJob(batch, RequestOptions.idempotencyKey("INV-0042")), 3);
```

## Pagination

Lists that can grow return one page and a `nextCursor`, `null` on the last page:

```java
String cursor = null;
do {
	ListJobItems200Response page = sculdoc.jobItems(job.getId(), "failed", 100, cursor);
	page.getItems().forEach(item -> System.out.println(item.getIndex() + " " + item.getError()));
	cursor = page.getNextCursor();
} while (cursor != null);
```

## Webhooks

Webhook deliveries and job callbacks are signed with HMAC-SHA256 over `<timestamp>.<raw body>`, in the
`X-Sculdoc-Signature` header (`t=<unix seconds>,v1=<hex>`). Verify the **raw** body, before parsing it:

```java
@PostMapping("/webhooks/sculdoc")
ResponseEntity<Void> receive(@RequestHeader(Webhooks.SIGNATURE_HEADER) String signature, @RequestBody String body) {
	WebhookEvent event;
	try {
		event = Webhooks.verify(System.getenv("SCULDOC_WEBHOOK_SECRET"), signature, body);
	} catch (WebhookSignatureException e) {
		return ResponseEntity.badRequest().build();
	}
	if (!alreadyProcessed(event.id())) handle(event); // deliveries may be retried: dedupe on the id
	return ResponseEntity.ok().build();
}
```

The secret is the `whsec_…` secret of the subscription, or the callback secret of the organization for the
`callbackUrl` of a job. Timestamps more than 5 minutes away are refused (`verify(secret, header, body, tolerance,
now)` changes the window). Event types: `job.completed`, `job.failed`, `job.lost`, `version.published`,
`version.deprecated`, `import.completed`, `import.failed`, `library.version.published`, `conformance.failed`; Sculdoc
Sign: `envelope.sent`, `envelope.viewed`, `recipient.signed`, `recipient.declined`, `envelope.completed`,
`envelope.expired`, `envelope.canceled` (`event.isSignEvent()` tells them apart, `event.signData()` reads their payload
as a `SignWebhookData`: `envelopeId()`, `title()`, `status()`, and the recipient, the reason or the digests); seal
mandates: `seal_mandate.activated`, `seal_mandate.canceled`, `seal_mandate.revoked`, `seal_mandate.expired`.

## Sculdoc Sign

Sculdoc Sign sends a PDF to recipients who sign it through the link e-mailed to them; the last signature seals the
final document with its evidence file. The calls need an API key with `sign` access (it sees the envelopes only):
render with a `render` key, then send with a `sign` key. `sign()` returns the operations, and the options of an
envelope are the generated `SignEnvelopeCreate` and `SignRecipientInput` models:

```java
SculdocClient signer = SculdocClient.builder()
	.baseUrl("https://sculdoc.com")
	.apiKey(System.getenv("SCULDOC_SIGN_KEY"))
	.build();

// generate, then have it signed: the stored PDF of a render, sent as it is
SignEnvelopePlaced envelope = signer.sign().fromRender(pdf.renderId(), new SignEnvelopeCreate()
	.title("Contract INV-0042")
	.documentType(SignEnvelopeCreate.DocumentTypeEnum.SERVICE_AGREEMENT)
	.recipients(List.of(new SignRecipientInput()
		.key("client").name("Ada Lovelace").email("ada@example.com")
		.preset(SignPreset.REINFORCED).phone("+33612345678")))
	.send(true));

// any PDF, uploaded as multipart: the anchors {{sign:client}} of its text place the fields of the recipient `client`
SignEnvelopePlaced draft = signer.sign().create(Files.readAllBytes(Path.of("agreement.pdf")), "agreement.pdf",
	new SignEnvelopeCreate()
		.title("Service agreement")
		.recipients(List.of(new SignRecipientInput()
			.key("client").name("Ada Lovelace").email("ada@example.com")
			.verifications(List.of(SignVerificationKind.EMAIL_LINK, SignVerificationKind.EMAIL_CODE))))
		.keepDocuments(false)); // keep the evidence only, once the envelope is closed
signer.sign().send(draft.getId());
```

- **Options**: what is left unset is not sent, and the API applies its defaults (parallel order, French, 30 days,
  reminders on days 2 and 5, a page of signatures for the signers no field places, the `simple` preset, the documents
  kept). The generated models start with empty lists, so an empty list is not sent either: `Sign.none()` sends one
  (`reminderDays(Sign.none())`: no reminder; `verifications(Sign.none())`: no verification, the sender hands the link
  over). `renderId` and `document` are set by `fromRender` and `create`.
- **Recipients**: `name`, `email`, `role` (`signer`, `approver`, `cc`), `routingOrder` (with `signingOrder`
  `SEQUENTIAL`), and what Sculdoc checks before their signature: `verifications` (`email_link`, `email_code`,
  `sms_code`) or a `preset` (`simple`, `reinforced`: link and code by SMS to `phone`). The level is deduced from them;
  `sign().guide()` gives the recommended and minimum level of each `documentType` (an envelope under the minimum is
  refused unless `levelAcknowledged(true)`).
- **Fields**: anchors in the text of the PDF (`{{sign:<key>}}`, `{{sign:<key>:initials}}`, `:date`, `:name`, with an
  optional size `:60x20` in mm), signature fields already in the PDF or coordinates (`fields`), or
  `sign().setFields(id, new SignFieldsUpdate()…)` on a draft; a page of signatures is added for the signers no field
  places (`signaturePage`).
- **Follow-up**: `get` (journal and check of its chain), `list`, `overview`, `remind`, `reassign` (correct an
  address), `unblockOtp`, `signingUrl` (a one-hour link for a recipient your application identified), `cancel`,
  `duplicate`, `delete` (a draft).
- **Documents** (`byte[]`): `document(id)` (final), `document(id, "prepared" | "original")`, `proof(id)` (the evidence
  file), `page(id, page[, width])` (PNG of a page), `appearance(id, recipientId)`.
- **Verification**: `verify(pdf[, fileName])` checks every signature of a PDF and finds its envelope;
  `verifyDigest(envelopeId, sha256)` asks whether an envelope recorded a document of this SHA-256. Public: any key, or
  none, may call it.

Errors of Sign are the typed exceptions above with a `sign.*` code, e.g. `ConflictException` `sign.not_draft` when
sending an envelope already sent, `ValidationException` `sign.level_below_minimum`.

## Other operations

`apiClient()` exposes the generated layer, configured with the API key, for any other operation the key may call:
PDF imports (`ImportsApi`: `listImports`, `getImport`, `getImportCandidates`), engines, folders, fonts, assets.
Convert its errors into the typed exceptions with `SculdocApiException.of(e)`:

```java
try {
	ModelImport imp = new ImportsApi(sculdoc.apiClient()).getImport(importId);
} catch (ApiException e) {
	throw SculdocApiException.of(e);
}
```

## Reference

| Method | Description |
|---|---|
| `render(template, version, data, options)` | Synchronous render of a pinned version, PDF streamed (`RenderedPdf`) |
| `render(request[, options])` | Synchronous render from a complete `RenderRequest` |
| `getRender(id)` | Details of a render |
| `getDocument(id)` | Signed URL of a stored PDF (a render, or an item of a batch) |
| `submitJob(request[, options])` | Submit an asynchronous job (one document or a batch) |
| `getJob(id)` | Status of a job |
| `waitForJob(id[, options])` | Poll until the job ends |
| `runJob(request[, options])` | `submitJob`, then `waitForJob` |
| `jobItems(id, status, limit, cursor)` | Documents of a batch, paginated |
| `jobOutput(id)` | Signed URL of the ZIP archive or merged PDF of a batch |
| `validate(template, version, data)`, `validate(request)` | Check data against the contract of a version, without rendering |
| `templates()` | Templates the API key can read |
| `versions(template)` | Versions of a template |
| `version(template, version)` | One version (a number, or `"latest"`) |
| `schema(template, version)` | JSON Schema of the data of a version |
| `sign().create`, `fromRender`, `get`, `list`, `send`, `setFields`, `page`, `remind`, `reassign`, `unblockOtp`, `duplicate`, `overview`, `signingUrl`, `cancel`, `delete`, `document`, `proof`, `appearance`, `guide`, `verify`, `verifyDigest` | Sculdoc Sign |
| `apiClient()` | The generated layer, for any other operation |
| `Webhooks.verify(secret, signature, body)` | Verify a webhook delivery and return its event |

## Example

`examples/RenderCertificate.java` validates data, renders a pinned version, runs a batch and handles a typed error.
`examples/SendForSignature.java` sends a render for signature by its id, uploads a PDF whose anchors place the
fields, sends it, hands a signing URL to a recipient, verifies a PDF and cancels. They run against any Sculdoc API, as
single source files (Java 17+):

```bash
SCULDOC_API_KEY=sk_… SCULDOC_TEMPLATE=certificate SCULDOC_VERSION=1 SCULDOC_DATA=data.json \
	java -cp "<sculdoc-client and its dependencies>" RenderCertificate.java
SCULDOC_API_KEY=sk_… SCULDOC_SIGN_KEY=sk_… SCULDOC_TEMPLATE=certificate SCULDOC_VERSION=1 SCULDOC_DATA=data.json \
	SCULDOC_SIGN_PDF=agreement.pdf java -cp "<sculdoc-client and its dependencies>" SendForSignature.java
```

## Versioning

The official clients (TypeScript, Python, Java, .NET, PHP and Go) share one version number and are released together,
following [Semantic Versioning](https://semver.org): a minor version adds operations of the API, and only a major
version removes or changes one. They call version 1 of the API (`/v1`), whose changes are only additions: a client
keeps working when the API evolves. Each release is described in
[CHANGELOG.md](https://github.com/Supscale/sculdoc-java/blob/main/CHANGELOG.md).

## Support

- [Integration guide](https://sculdoc.com/en/docs/integration) · [Webhooks](https://sculdoc.com/en/docs/webhooks)
- [Sculdoc Sign](https://sculdoc.com/en/docs/sign) · [Levels of signature](https://sculdoc.com/en/docs/sign-levels)
- [API reference](https://sculdoc.com/en/docs/api)
- Questions and bug reports: [issues of this repository](https://github.com/Supscale/sculdoc-java/issues), or
  [contact@supscale.com](mailto:contact@supscale.com).

## Security

Please do not report a vulnerability in a public issue: follow
[SECURITY.md](https://github.com/Supscale/sculdoc-java/blob/main/SECURITY.md).

## License

[Apache-2.0](https://github.com/Supscale/sculdoc-java/blob/main/LICENSE). Copyright 2026 Supscale.
