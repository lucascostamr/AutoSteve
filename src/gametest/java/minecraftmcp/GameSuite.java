package minecraftmcp;

import com.google.gson.JsonObject;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/** What every group of game tests needs: the game, the world and the model's side of the connection. */
@SuppressWarnings("UnstableApiUsage")
abstract class GameSuite {
	static ClientGameTestContext game;
	static TestSingleplayerContext world;
	static McpClient mcp;

	/** Every test starts at the same spot, looking south over flat ground. */
	static void test(String name, Runnable body) {
		world.getServer().runCommand("tp @a 5.5 -60 7.5 0 0");
		game.waitTicks(10);
		body.run();
		System.out.println("PASSED " + name);
	}

	static String result(CompletableFuture<McpClient.Result> reply) {
		return await(reply).json().get("result").getAsString();
	}

	/** The game only ticks while the test waits, so replies must be awaited tick by tick. */
	static McpClient.Result call(String tool, String arguments) {
		return await(mcp.call(tool, arguments));
	}

	static McpClient.Result await(CompletableFuture<McpClient.Result> reply) {
		game.waitFor(client -> reply.isDone(), 20 * 30);
		return reply.join();
	}

	static void command(String command) {
		world.getServer().runCommand(command);
	}

	static void check(boolean condition, Object actual) {
		if (!condition) {
			throw new AssertionError("Unexpected: " + actual);
		}
	}

	/** Asks again while the answer is "still working", as the model is told to. */
	static JsonObject finish(String tool, String arguments) {
		JsonObject reply = call(tool, arguments).json();
		for (int again = 0; again < 10 && reply.has("result") && reply.get("result").getAsString().equals("still working"); again++) {
			reply = call(tool, arguments).json();
		}
		check(reply.has("result"), reply);
		return reply;
	}

	static int count(String item) {
		int total = 0;
		for (var entry : call("inventory", "{}").json().getAsJsonArray("items")) {
			if (entry.getAsJsonObject().get("item").getAsString().equals(item)) {
				total += entry.getAsJsonObject().get("count").getAsInt();
			}
		}
		return total;
	}
}
