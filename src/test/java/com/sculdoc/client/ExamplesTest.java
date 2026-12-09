package com.sculdoc.client;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The examples of the README compile against the client (they call a real API: not run here). */
class ExamplesTest {
	@Test
	void compile(@TempDir Path out) throws Exception {
		JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
		List<String> sources;
		try (var files = Files.list(Path.of("examples"))) {
			sources = files.filter(p -> p.toString().endsWith(".java")).map(Path::toString).toList();
		}
		assertTrue(!sources.isEmpty(), "no example found");
		StringWriter errors = new StringWriter();
		List<String> options = List.of("-d", out.toString(), "-cp", System.getProperty("java.class.path"), "-proc:none");
		var files = javac.getStandardFileManager(null, null, null);
		boolean ok = javac.getTask(errors, files, null, options, null, files.getJavaFileObjectsFromStrings(sources))
				.call();
		assertTrue(ok, errors.toString());
		assertTrue(new File(out.toFile(), "RenderCertificate.class").exists());
		assertTrue(new File(out.toFile(), "SendForSignature.class").exists());
	}
}
