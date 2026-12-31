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

	/** @param args the server's address and token */
	public static void main(String[] args) throws IOException {
		HttpClient http = HttpClient.newHttpClient();
		BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
		PrintStream out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
		List<CompletableFuture<Void>> running = new ArrayList<>();
		for (String line = in.readLine(); line != null; line = in.readLine()) {
			HttpRequest request = HttpRequest.newBuilder(URI.create(args[0])).header("Authorization", "Bearer " + args[1])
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

	/** An error answer for the message, or null if it did not ask for an answer. */
	private static String unreachable(String message) {
		var id = java.util.regex.Pattern.compile("\"id\"\\s*:\\s*(\\d+|\"[^\"\\\\]*\")").matcher(message);
		return !id.find() ? null : "{\"jsonrpc\":\"2.0\",\"id\":" + id.group(1) + ",\"error\":{\"code\":-32000,\"message\":"
				+ "\"Minecraft is not reachable. Ask the user to start it and type /autosteve on.\"}}";
	}
}
