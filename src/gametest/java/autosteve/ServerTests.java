package autosteve;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Who may talk to the game. */
class ServerTests extends GameSuite {
	private static final String STATUS = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/call\",\"params\":{\"name\":\"status\"}}";

	void run() {
		test("the official MCP client can connect and call a tool", this::officialClientWorks);
		test("an app that can only start a program connects through the bridge", this::bridgeWorks);
		test("callers without the token and web pages are refused", this::refusesStrangers);
	}

	private void officialClientWorks() {
		sdkClient("node", System.getProperty("autosteve.sdkClient"), "http", mcp.url, mcp.token);
	}

	/** Starts the program exactly as the copied settings say. */
	private void bridgeWorks() {
		game.runOnClient(client -> client.player.connection.sendCommand("autosteve on stdio"));
		game.waitTicks(5);
		String copied = game.computeOnClient(client -> client.keyboardHandler.getClipboard());
		JsonObject server = JsonParser.parseString(copied).getAsJsonObject().getAsJsonObject("mcpServers").getAsJsonObject("autosteve");
		List<String> command = new ArrayList<>(List.of("node", System.getProperty("autosteve.sdkClient"), "stdio",
				server.get("command").getAsString()));
		server.getAsJsonArray("args").forEach(arg -> command.add(arg.getAsString()));
		sdkClient(command.toArray(String[]::new));
	}

	private void sdkClient(String... command) {
		try {
			Process process = new ProcessBuilder(command)
					.redirectError(ProcessBuilder.Redirect.INHERIT).start();
			game.waitFor(client -> !process.isAlive(), 20 * 30);
			String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
			check(process.exitValue() == 0 && output.contains("tools=20") && output.contains("health") && output.contains("instructions=true"), output);
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}

	private void refusesStrangers() {
		check(status(mcp.post(STATUS, new String[0])) == 401, "no token");
		check(status(mcp.post(STATUS, "Authorization", "Bearer wrong")) == 401, "wrong token");
		check(status(mcp.post(STATUS, "Authorization", "Bearer " + mcp.token, "Origin", "https://example.com")) == 403, "a web page");
		check(status(mcp.post("not json")) == 400, "nonsense");
	}

	private static int status(java.util.concurrent.CompletableFuture<java.net.http.HttpResponse<String>> response) {
		game.waitFor(client -> response.isDone(), 20 * 30);
		return response.join().statusCode();
	}
}
