// End-to-end tour of the client against a Sculdoc API: validate data against the contract of a pinned version,
// render it, render a batch of two documents as a ZIP archive, then handle a typed error.
//
//   SCULDOC_API_KEY  API key of the organization (required)
//   SCULDOC_URL      origin of the API (default https://sculdoc.com)
//   SCULDOC_TEMPLATE slug of a published template (default certificate)
//   SCULDOC_VERSION  version number to pin (default 1)
//   SCULDOC_DATA     JSON file with data following the contract of that version (required)
//   SCULDOC_OUT      directory of the rendered PDF (default: the current directory)
//
//   ./mvnw -q -B package -DskipTests dependency:build-classpath -Dmdep.outputFile=target/classpath.txt
//   java -cp "target/classes:$(cat target/classpath.txt)" examples/RenderCertificate.java
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sculdoc.client.RenderOptions;
import com.sculdoc.client.RenderedPdf;
import com.sculdoc.client.RequestOptions;
import com.sculdoc.client.SculdocClient;
import com.sculdoc.client.ValidationException;
import com.sculdoc.client.WaitOptions;
import com.sculdoc.client.generated.model.BatchItem;
import com.sculdoc.client.generated.model.Job;
import com.sculdoc.client.generated.model.JobOutput;
import com.sculdoc.client.generated.model.JobRequest;
import com.sculdoc.client.generated.model.ValidateRequestVersion;
import com.sculdoc.client.generated.model.Validation;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class RenderCertificate {
	private static String env(String name, String fallback) {
		String value = System.getenv(name);
		if (value != null && !value.isEmpty()) return value;
		if (fallback == null) throw new IllegalStateException(name + " is required");
		return fallback;
	}

	public static void main(String[] args) throws Exception {
		String template = env("SCULDOC_TEMPLATE", "certificate");
		int version = Integer.parseInt(env("SCULDOC_VERSION", "1"));
		Object data = new ObjectMapper().readValue(Path.of(env("SCULDOC_DATA", null)).toFile(), Object.class);
		// #region sample
		SculdocClient client = SculdocClient.builder()
				.baseUrl(env("SCULDOC_URL", "https://sculdoc.com"))
				.apiKey(env("SCULDOC_API_KEY", null))
				.build();
		// #endregion

		// 1. Dry run: the data is checked against the contract of the version, every issue with its JSON path
		Validation report = client.validate(template, version, data);
		if (!Boolean.TRUE.equals(report.getValid())) {
			report.getIssues().forEach(i -> System.err.println(i.getPath() + ": " + i.getMessage()));
			System.exit(1);
		}
		System.out.println("data valid for " + template + " v" + version);

		// 2. Synchronous render of the pinned version (production callers never render `latest`)
		// #region sample
		Path file = Path.of(env("SCULDOC_OUT", "."), template + "-v" + version + ".pdf");
		try (RenderedPdf pdf = client.render(template, version, data, new RenderOptions())) {
			pdf.writeTo(file);
			System.out.println("render " + pdf.renderId() + ": " + pdf.pages() + " page(s), sha256 " + pdf.sha256()
					+ " -> " + file);
		}
		// #endregion

		// 3. Batch of two documents in one ZIP archive, polled with exponential backoff; the idempotency key makes a
		//    retry of this call return the same job
		JobRequest batch = new JobRequest()
				.template(template)
				.version(new ValidateRequestVersion(version))
				.items(List.of(
						new BatchItem().data(data).filename("first.pdf"),
						new BatchItem().data(data).filename("second.pdf")))
				.output(JobRequest.OutputEnum.ZIP);
		String jobId = client.submitJob(batch, RequestOptions.idempotencyKey("example-" + UUID.randomUUID()))
				.getId();
		Job job = client.waitForJob(jobId, new WaitOptions());
		JobOutput archive = client.jobOutput(job.getId());
		System.out.println("job " + job.getId() + ": " + archive.getContentType() + ", " + archive.getSize()
				+ " bytes, " + archive.getUrl());

		// 4. Typed errors: data the contract refuses is a ValidationException (422) with its stable code and issues
		try (RenderedPdf ignored = client.render(template, version, Map.of(), new RenderOptions())) {
			throw new IllegalStateException("empty data should have been refused");
		} catch (ValidationException e) {
			System.out.println("refused as expected: " + e.status() + " " + e.code() + ", " + e.issues().size()
					+ " issue(s), request " + e.requestId());
		}
	}
}
