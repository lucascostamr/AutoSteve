package autosteve;

import java.io.IOException;
import java.nio.file.Files;
import com.google.gson.JsonParser;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

@SuppressWarnings("UnstableApiUsage")
public class PlayGameTest extends GameSuite implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		game = context;
		McpClient afterLeaving;
		WalkTests walking = new WalkTests();
		CompletableFuture<McpClient.Result> unfinished;
		CompletableFuture<McpClient.Result> lastMoment;
		try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
			world = singleplayer;
			world.getConnection().waitForChunksRender();
			command("gamemode survival @a");
			afterLeaving = connect();
			mcp = afterLeaving;
			walking.run();
			new SightTests().run();
			new PackTests().run();
			new KeyTests().run();
			new ActionTests().run();
			new SurvivalTests().run();
			new ServerTests().run();
			command("tp @a 5.5 -60 7.5 0 0");
			game.waitTicks(10);
			unfinished = walking.walkFar();
			lastMoment = mcp.call("status", "{}");
		}
		check(await(unfinished).error(), unfinished);
		await(lastMoment);
		check(await(afterLeaving.call("status", "{}")).error(), "answered without a world");
		System.out.println("PASSED leaving the world ends the walk");
		System.out.println("ALL GAME TESTS PASSED");
	}

	/** Turns the server on the way a user does, and checks that nothing answers before that. */
	private static McpClient connect() {
		Path file = FabricLoader.getInstance().getConfigDir().resolve("autosteve.json");
		sendCommand("autosteve on");
		sendCommand("autosteve off");
		McpClient closed = new McpClient("http://127.0.0.1:25599/mcp", "");
		var refused = closed.post("{}");
		game.waitFor(client -> refused.isDone(), 20 * 30);
		check(refused.isCompletedExceptionally(), "something answers while off");
		closed.close();

		sendCommand("autosteve on");
		try {
			String token = JsonParser.parseString(Files.readString(file)).getAsJsonObject().get("token").getAsString();
			String copied = game.computeOnClient(client -> client.keyboardHandler.getClipboard());
			check(copied.contains("\"mcpServers\"") && copied.contains("/mcp") && copied.contains("Bearer " + token), "settings: " + copied.length());
			sendCommand("autosteve on claude");
			copied = game.computeOnClient(client -> client.keyboardHandler.getClipboard());
			check(copied.startsWith("claude mcp add --transport http autosteve ") && copied.contains(token), "command: " + copied.length());
			System.out.println("PASSED the server only listens once turned on, and copies the connect command");
			return new McpClient("http://127.0.0.1:25599/mcp", token);
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}

	private static void sendCommand(String command) {
		game.runOnClient(client -> client.player.connection.sendCommand(command));
		game.waitTicks(5);
	}
}
