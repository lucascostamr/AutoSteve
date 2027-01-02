package autosteve;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The MCP server the AI connects to (Streamable HTTP, one JSON answer per request). It only listens on this computer,
 * only after the user turned it on, and only to callers that know the token.
 */
final class McpServer {
	/** The key of a reply under which a tool puts a PNG, in base64. */
	static final String IMAGE = "image";
	private static final Logger LOG = LoggerFactory.getLogger("autosteve");
	private static final Gson GSON = new GsonBuilder().serializeNulls().create();
	private static final int DEFAULT_PORT = 25599;
	private static final int MAX_BODY = 64 * 1024;

	private final Minecraft client;
	private final Tools tools;
	private final Path file = FabricLoader.getInstance().getConfigDir().resolve("autosteve.json");
	private final JsonArray toolList = JsonParser.parseString(resource("tools.json")).getAsJsonArray();
	/** How this server behaves, for models that have never used it. */
	private final String instructions = resource("instructions.txt");
	/** Calls still being answered, by their JSON-RPC id, so that cancelling one can stop what it started. */
	private final Map<String, CompletableFuture<JsonObject>> running = new ConcurrentHashMap<>();
	private HttpServer server;

	McpServer(Minecraft client, Tools tools) {
		this.client = client;
		this.tools = tools;
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) -> dispatcher.register(
				ClientCommandManager.literal("autosteve")
						.then(ClientCommandManager.literal("on").executes(run -> {
							run.getSource().sendFeedback(Component.literal(turnOn("json")));
							return 1;
						}).then(ClientCommandManager.literal("claude").executes(run -> {
							run.getSource().sendFeedback(Component.literal(turnOn("claude")));
							return 1;
						})).then(ClientCommandManager.literal("stdio").executes(run -> {
							run.getSource().sendFeedback(Component.literal(turnOn("stdio")));
							return 1;
						})))
						.then(ClientCommandManager.literal("off").executes(run -> {
							run.getSource().sendFeedback(Component.literal(turnOff()));
							return 1;
						}))));
		ClientLifecycleEvents.CLIENT_STOPPING.register(stopping -> close());
		JsonObject config = config();
		if (config.has("enabled") && config.get("enabled").getAsBoolean()) {
			listen(config);
		}
	}

	/**
	 * @param setup which form of the connection to copy
	 * @return what happened, for the user
	 */
	private String turnOn(String setup) {
		JsonObject config = config();
		if (!config.has("token")) {
			byte[] token = new byte[32];
			new SecureRandom().nextBytes(token);
			config.addProperty("token", HexFormat.of().formatHex(token));
		}
		config.addProperty("enabled", true);
		if (!save(config)) {
			return "Could not save the settings, so AutoSteve stays off.";
		}
		close(); // the settings file may have changed since the server started
		if (!listen(config)) {
			return "Port " + port(config) + " is in use. Change \"port\" in config/autosteve.json.";
		}
		// The clipboard, not the chat: chat is written to the log and shows up in recordings.
		client.keyboardHandler.setClipboard(connection(setup, "http://127.0.0.1:" + port(config) + "/mcp",
				config.get("token").getAsString()));
		String what = switch (setup) {
			case "claude" -> "The command for Claude Code is in your clipboard: paste it in a terminal.";
			case "stdio" -> "The MCP settings for apps that start a program are in your clipboard: paste them into your AI app.";
			default -> "The MCP settings are in your clipboard: paste them into your AI app."
					+ " For Claude Code use /autosteve on claude, and if your app cannot use a web address, /autosteve on stdio.";
		};
		return "AutoSteve is on. " + what + " They hold a secret, so do not share them.";
	}

	/** What an AI app needs to connect, in the form it takes. */
	private static String connection(String setup, String url, String token) {
		if (setup.equals("claude")) {
			return "claude mcp add --transport http autosteve " + url + " --header \"Authorization: Bearer " + token + "\"";
		}
		JsonObject server = new JsonObject();
		if (setup.equals("stdio")) {
			// The Java the game runs on, so there is nothing to install.
			server.addProperty("command", Path.of(System.getProperty("java.home"), "bin", "java").toString());
			JsonArray args = new JsonArray();
			args.add("-cp");
			args.add(ownJar());
			args.add(Bridge.class.getName());
			args.add(url);
			server.add("args", args);
			// In the environment, where other users of this computer cannot read it, unlike the arguments.
			JsonObject env = new JsonObject();
			env.addProperty("AUTOSTEVE_TOKEN", token);
			server.add("env", env);
		} else {
			server.addProperty("type", "http");
			server.addProperty("url", url);
			JsonObject headers = new JsonObject();
			headers.addProperty("Authorization", "Bearer " + token);
			server.add("headers", headers);
		}
		JsonObject servers = new JsonObject();
		servers.add("autosteve", server);
		JsonObject settings = new JsonObject();
		settings.add("mcpServers", servers);
		return new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(settings);
	}

	private String turnOff() {
		JsonObject config = config();
		config.addProperty("enabled", false);
		boolean saved = save(config);
		close();
		tools.takeBack();
		return saved ? "AutoSteve is off. Nothing can connect." : "AutoSteve is off for now, but that could not be saved.";
	}

	private boolean listen(JsonObject config) {
		if (!config.has("token")) {
			return false;
		}
		try {
			HttpServer created = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), port(config)), 0);
			String expected = "Bearer " + config.get("token").getAsString();
			created.createContext("/mcp", exchange -> serve(exchange, expected));
			created.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
			created.start();
			server = created;
			return true;
		} catch (IOException | IllegalArgumentException e) {
			LOG.error("The AI cannot connect: {}", e.getMessage());
			return false;
		}
	}

	private void close() {
		if (server != null) {
			server.stop(0);
			server = null;
		}
	}

	private void serve(HttpExchange exchange, String expected) throws IOException {
		try (exchange) {
			// Web pages always send an Origin, programs do not: no page in a browser gets to talk to the game.
			if (exchange.getRequestHeaders().containsKey("Origin")) {
				exchange.sendResponseHeaders(403, -1);
				return;
			}
			String given = exchange.getRequestHeaders().getFirst("Authorization");
			if (given == null || !MessageDigest.isEqual(given.getBytes(StandardCharsets.UTF_8), expected.getBytes(StandardCharsets.UTF_8))) {
				exchange.sendResponseHeaders(401, -1);
				return;
			}
			if (!exchange.getRequestMethod().equals("POST")) {
				exchange.sendResponseHeaders(405, -1);
				return;
			}
			byte[] body = exchange.getRequestBody().readNBytes(MAX_BODY + 1);
			if (body.length > MAX_BODY) {
				exchange.sendResponseHeaders(413, -1);
				return;
			}
			JsonObject reply;
			try {
				reply = answer(JsonParser.parseString(new String(body, StandardCharsets.UTF_8)).getAsJsonObject());
			} catch (RuntimeException e) {
				exchange.sendResponseHeaders(400, -1);
				return;
			}
			if (reply == null) {
				exchange.sendResponseHeaders(202, -1);
				return;
			}
			byte[] bytes = GSON.toJson(reply).getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().set("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, bytes.length);
			exchange.getResponseBody().write(bytes);
		}
	}

	/** @return the response, or null for a notification */
	private JsonObject answer(JsonObject request) {
		String method = request.get("method").getAsString();
		JsonObject params = request.has("params") ? request.getAsJsonObject("params") : new JsonObject();
		JsonElement id = request.get("id");
		if (id == null) {
			if (method.equals("notifications/cancelled") && params.has("requestId")
					&& running.containsKey(params.get("requestId").toString())) {
				tools.call("stop", new JsonObject());
			}
			return null;
		}
		JsonObject response = new JsonObject();
		response.addProperty("jsonrpc", "2.0");
		response.add("id", id);
		switch (method) {
			case "initialize" -> response.add("result", initialized(params));
			case "ping" -> response.add("result", new JsonObject());
			case "tools/list" -> {
				JsonObject result = new JsonObject();
				result.add("tools", toolList);
				response.add("result", result);
			}
			case "tools/call" -> response.add("result", called(id.toString(), params));
			default -> {
				JsonObject error = new JsonObject();
				error.addProperty("code", -32601);
				error.addProperty("message", "Method not found");
				response.add("error", error);
			}
		}
		return response;
	}

	private JsonObject initialized(JsonObject params) {
		JsonObject result = new JsonObject();
		// Older versions allow batched messages, which are not supported, so they are offered a newer one.
		String asked = params.has("protocolVersion") ? params.get("protocolVersion").getAsString() : "";
		result.addProperty("protocolVersion", asked.equals("2025-11-25") ? asked : "2025-06-18");
		JsonObject capabilities = new JsonObject();
		capabilities.add("tools", new JsonObject());
		result.add("capabilities", capabilities);
		JsonObject info = new JsonObject();
		info.addProperty("name", "autosteve");
		info.addProperty("version", FabricLoader.getInstance().getModContainer("autosteve")
				.map(mod -> mod.getMetadata().getVersion().getFriendlyString()).orElse("unknown"));
		result.add("serverInfo", info);
		result.addProperty("instructions", instructions);
		return result;
	}

	private JsonObject called(String id, JsonObject params) {
		CompletableFuture<JsonObject> call = tools.call(params.get("name").getAsString(),
				params.has("arguments") ? params.getAsJsonObject("arguments") : new JsonObject())
				.exceptionally(e -> Tools.error("Invalid arguments."));
		running.put(id, call);
		JsonObject reply = call.join();
		running.remove(id, call);

		// A picture goes as one, so that the model sees it instead of reading it.
		JsonElement image = reply.remove(IMAGE);
		JsonObject text = new JsonObject();
		text.addProperty("type", "text");
		text.addProperty("text", GSON.toJson(reply));
		JsonArray content = new JsonArray();
		content.add(text);
		if (image != null) {
			JsonObject picture = new JsonObject();
			picture.addProperty("type", "image");
			picture.add("data", image);
			picture.addProperty("mimeType", "image/png");
			content.add(picture);
		}
		JsonObject result = new JsonObject();
		result.add("content", content);
		result.addProperty("isError", reply.has("error"));
		return result;
	}

	/** Where the game loaded this mod from, which is what the relay has to be started from. */
	private static String ownJar() {
		try {
			return Path.of(Bridge.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
		} catch (URISyntaxException e) {
			throw new IllegalStateException(e);
		}
	}

	private static int port(JsonObject config) {
		return config.has("port") ? config.get("port").getAsInt() : DEFAULT_PORT;
	}

	private JsonObject config() {
		try {
			return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
		} catch (NoSuchFileException e) {
			return new JsonObject();
		} catch (IOException | RuntimeException e) {
			LOG.warn("Could not read {}, so AutoSteve stays off", file, e);
			return new JsonObject();
		}
	}

	private boolean save(JsonObject config) {
		try {
			Files.writeString(file, GSON.toJson(config));
			if (file.getFileSystem().supportedFileAttributeViews().contains("posix")) {
				Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
			}
			return true;
		} catch (IOException e) {
			LOG.warn("Could not save {}", file, e);
			return false;
		}
	}

	private static String resource(String name) {
		try (InputStream in = McpServer.class.getResourceAsStream("/assets/autosteve/" + name)) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new IllegalStateException(name + " is missing from the jar", e);
		}
	}
}
