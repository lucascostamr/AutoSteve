package autosteve;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * For AI apps that can only start a program and talk to it (MCP over stdio): passes each message to the server in the
 * game. Runs on its own, outside the game, so it uses nothing but the JDK.
 */
public final class Bridge {
	private Bridge() {
	}

	/** @param args the server's address. The token comes in AUTOSTEVE_TOKEN. */
	public static void main(String[] args) throws IOException {
		HttpClient http = HttpClient.newHttpClient();
		String token = System.getenv("AUTOSTEVE_TOKEN");
		BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
		PrintStream out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
		List<CompletableFuture<Void>> running = new ArrayList<>();
		for (String line = in.readLine(); line != null; line = in.readLine()) {
			HttpRequest request = HttpRequest.newBuilder(URI.create(args[0])).header("Authorization", "Bearer " + token)
					.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(line)).build();
			String sent = line;
			// Without waiting, so that a cancellation can follow a call that has not been answered.
			running.add(http.sendAsync(request, HttpResponse.BodyHandlers.ofString()).handle((response, failure) -> {
				String reply = failure == null && response.statusCode() == 200 ? response.body()
						: failure == null && response.statusCode() == 202 ? null : unreachable(sent);
				if (reply != null) {
					synchronized (out) {
						out.println(reply);
					}
				}
				return null;
			}));
			running.removeIf(CompletableFuture::isDone);
		}
		running.forEach(CompletableFuture::join);
	}

	/** The message's own id, as written. Ids inside its parameters do not count. */
	static String id(String message) {
		var tokens = java.util.regex.Pattern.compile("\"(?:\\\\.|[^\"\\\\])*\"|[{}\\[\\]:,]|[^{}\\[\\]:,\"\\s]+").matcher(message);
		int depth = 0;
		String previous = "";
		String key = "";
		while (tokens.find()) {
			String token = tokens.group();
			if (depth == 1 && previous.equals(":") && key.equals("\"id\"")) {
				return token;
			}
			if (token.equals("{") || token.equals("[")) {
				depth++;
			} else if (token.equals("}") || token.equals("]")) {
				depth--;
			} else if (token.equals(":")) {
				key = previous;
			}
			previous = token;
		}
		return null;
	}

	/** An error answer for the message, or null if it did not ask for an answer. */
	private static String unreachable(String message) {
		String id = id(message);
		return id == null ? null : "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"error\":{\"code\":-32000,\"message\":"
				+ "\"Minecraft is not reachable. Ask the user to start it and type /autosteve on.\"}}";
	}
}
