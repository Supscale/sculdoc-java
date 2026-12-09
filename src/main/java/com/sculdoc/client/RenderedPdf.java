package com.sculdoc.client;

import com.sculdoc.client.generated.model.Warning;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

/**
 * A synchronous render: the PDF as a stream (read it once, then close), and what the API reported about it.
 *
 * <pre>{@code
 * try (RenderedPdf pdf = client.render("invoice", 3, data, new RenderOptions())) {
 *     pdf.writeTo(Path.of("invoice.pdf"));
 * }
 * }</pre>
 */
public final class RenderedPdf implements AutoCloseable {
	private final String renderId;
	private final Integer version;
	private final Integer pages;
	private final String sha256;
	private final String retention;
	private final List<Warning> warnings;
	private final InputStream body;

	RenderedPdf(
			String renderId,
			Integer version,
			Integer pages,
			String sha256,
			String retention,
			List<Warning> warnings,
			InputStream body) {
		this.renderId = renderId;
		this.version = version;
		this.pages = pages;
		this.sha256 = sha256;
		this.retention = retention;
		this.warnings = List.copyOf(warnings);
		this.body = body;
	}

	/**
	 * Id of the render and of the stored document: {@link SculdocClient#getDocument(String)} returns a signed URL of
	 * the PDF later; with the retention {@code none} or {@code until_download}, the document is not stored (this
	 * response was its download).
	 *
	 * @return the id
	 */
	public String renderId() {
		return renderId;
	}

	/**
	 * Version rendered ({@code latest} resolved).
	 *
	 * @return the version number, or null
	 */
	public Integer version() {
		return version;
	}

	/**
	 * Page count of the PDF.
	 *
	 * @return the page count, or null
	 */
	public Integer pages() {
		return pages;
	}

	/**
	 * SHA-256 digest of the PDF (hexadecimal).
	 *
	 * @return the digest, or null
	 */
	public String sha256() {
		return sha256;
	}

	/**
	 * Retention applied to the document (header {@code x-sculdoc-retention}).
	 *
	 * @return {@code organization}, {@code legal}, {@code days}, {@code until_download} or {@code none}; null when the
	 *     API did not report it
	 */
	public String retention() {
		return retention;
	}

	/**
	 * Warnings of the API about this render, e.g. {@code version.latest}.
	 *
	 * @return the warnings, possibly empty
	 */
	public List<Warning> warnings() {
		return warnings;
	}

	/**
	 * The PDF, streamed from the API: read it once.
	 *
	 * @return the stream
	 */
	public InputStream body() {
		return body;
	}

	/**
	 * Reads the whole PDF, then closes the stream.
	 *
	 * @return the bytes of the PDF
	 */
	public byte[] bytes() {
		try (InputStream in = body) {
			return in.readAllBytes();
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Streams the PDF into a file (replaced if it exists), then closes the stream.
	 *
	 * @param file the destination
	 * @return {@code file}
	 */
	public Path writeTo(Path file) {
		try (InputStream in = body) {
			Files.copy(in, file, StandardCopyOption.REPLACE_EXISTING);
			return file;
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** Closes the stream of the PDF (and the HTTP connection). */
	@Override
	public void close() {
		try {
			body.close();
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}
}
