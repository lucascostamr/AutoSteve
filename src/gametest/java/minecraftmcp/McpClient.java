package minecraftmcp;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/** Talks to the real MCP server over stdio, exactly as Claude Code would. */
final class McpClient implements AutoCloseable {
	record Result(boolean error, String text) {
		JsonObject json() {
			return JsonParser.parseString(text).getAsJsonObject();
		}
	}

	private final Process process;
	private final PrintStream out;
	private final Map<Integer, CompletableFuture<JsonObject>> pending = new ConcurrentHashMap<>();
	private int lastId;

	McpClient() throws IOException {
		process = new ProcessBuilder("node", System.getProperty("minecraftmcp.server"))
				.redirectError(ProcessBuilder.Redirect.INHERIT).start();
		out = new PrintStream(process.getOutputStream(), true, StandardCharsets.UTF_8);
		BufferedReader in = process.inputReader(StandardCharsets.UTF_8);
		Thread.ofVirtual().start(() -> in.lines().map(line -> JsonParser.parseString(line).getAsJsonObject())
				.filter(message -> message.has("id"))
				.forEach(message -> pending.remove(message.get("id").getAsInt()).complete(message)));
		request("initialize", """
				{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"gametest","version":"1"}}""").join();
		out.println("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}");
	}

	CompletableFuture<Result> call(String tool, String arguments) {
		return request("tools/call", "{\"name\":\"" + tool + "\",\"arguments\":" + arguments + "}").thenApply(message -> {
			JsonObject result = message.getAsJsonObject("result");
			return new Result(result.has("isError") && result.get("isError").getAsBoolean(),
					result.getAsJsonArray("content").get(0).getAsJsonObject().get("text").getAsString());
		});
	}

	/** Cancels the most recent request, as Claude Code does when the user interrupts it. */
	void cancelLast() {
		out.println("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/cancelled\",\"params\":{\"requestId\":" + lastId + "}}");
	}

	private CompletableFuture<JsonObject> request(String method, String params) {
		int id = ++lastId;
		CompletableFuture<JsonObject> reply = new CompletableFuture<>();
		pending.put(id, reply);
		out.println("{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"" + method + "\",\"params\":" + params.strip() + "}");
		return reply;
	}

	@Override
	public void close() {
		process.destroy();
	}
}
