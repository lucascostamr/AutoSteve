package autosteve;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.CompletableFuture;

/** Talks to the mod's MCP server over HTTP. A separate test checks that the official MCP client can, too. */
final class McpClient implements AutoCloseable {
	record Result(boolean error, String text, String image) {
		JsonObject json() {
			return JsonParser.parseString(text).getAsJsonObject();
		}
	}

	final String url;
	final String token;
	private final HttpClient http = HttpClient.newHttpClient();
	private int lastId;

	McpClient(String url, String token) {
		this.url = url;
		this.token = token;
	}

	CompletableFuture<Result> call(String tool, String arguments) {
		return post("{\"jsonrpc\":\"2.0\",\"id\":" + ++lastId + ",\"method\":\"tools/call\",\"params\":{\"name\":\""
				+ tool + "\",\"arguments\":" + arguments + "}}").thenApply(response -> {
					JsonObject result = JsonParser.parseString(response.body()).getAsJsonObject().getAsJsonObject("result");
					var content = result.getAsJsonArray("content");
					return new Result(result.get("isError").getAsBoolean(), content.get(0).getAsJsonObject().get("text").getAsString(),
							content.size() > 1 ? content.get(1).getAsJsonObject().get("data").getAsString() : null);
				});
	}

	/** Cancels the most recent request, as Claude Code does when the user interrupts it. */
	void cancelLast() {
		post("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/cancelled\",\"params\":{\"requestId\":" + lastId + "}}");
	}

	CompletableFuture<HttpResponse<String>> post(String body) {
		return post(body, "Authorization", "Bearer " + token);
	}

	CompletableFuture<HttpResponse<String>> post(String body, String... headers) {
		var request = HttpRequest.newBuilder(URI.create(url)).header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(body));
		if (headers.length > 0) {
			request.headers(headers);
		}
		return http.sendAsync(request.build(), HttpResponse.BodyHandlers.ofString());
	}

	@Override
	public void close() {
		http.shutdownNow();
	}
}
