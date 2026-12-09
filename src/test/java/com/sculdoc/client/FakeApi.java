package com.sculdoc.client;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** A local HTTP server answering canned responses per "METHOD /path", recording the requests it received. */
final class FakeApi implements AutoCloseable {
	record Received(String method, String path, String query, Map<String, List<String>> headers, String body) {}

	record Answer(int status, Map<String, String> headers, byte[] body) {
		static Answer json(int status, String json, Map<String, String> headers) {
			Map<String, String> h = new java.util.HashMap<>(headers);
			h.put("Content-Type", "application/json");
			return new Answer(status, h, json.getBytes(StandardCharsets.UTF_8));
		}

		static Answer json(int status, String json) {
			return json(status, json, Map.of());
		}
	}

	private final HttpServer server;
	private final Map<String, List<Answer>> answers = new ConcurrentHashMap<>();
	final List<Received> received = new CopyOnWriteArrayList<>();

	FakeApi() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", this::handle);
		server.start();
	}

	String url() {
		return "http://127.0.0.1:" + server.getAddress().getPort();
	}

	/** Answers in sequence (the last one repeats). */
	FakeApi on(String route, Answer... sequence) {
		answers.put(route, new CopyOnWriteArrayList<>(List.of(sequence)));
		return this;
	}

	private void handle(HttpExchange x) throws IOException {
		String body = new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
		String path = x.getRequestURI().getPath();
		received.add(new Received(x.getRequestMethod(), path, x.getRequestURI().getQuery(), x.getRequestHeaders(), body));
		List<Answer> seq = answers.get(x.getRequestMethod() + " " + path);
		Answer a = seq == null
				? Answer.json(404, "{\"error\":{\"code\":\"not_found\",\"message\":\"route\",\"issues\":[]},\"requestId\":\"r\"}")
				: seq.size() > 1 ? seq.remove(0) : seq.get(0);
		a.headers().forEach((k, v) -> x.getResponseHeaders().add(k, v));
		x.sendResponseHeaders(a.status(), a.body().length == 0 ? -1 : a.body().length);
		try (OutputStream out = x.getResponseBody()) {
			out.write(a.body());
		}
	}

	@Override
	public void close() {
		server.stop(0);
	}
}
