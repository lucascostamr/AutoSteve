package minecraftmcp;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

@SuppressWarnings("UnstableApiUsage")
public class PlayGameTest extends GameSuite implements FabricClientGameTest {
	private static final Path SOCKET = Path.of(System.getenv("XDG_RUNTIME_DIR"), "minecraft-mcp.sock");

	@Override
	public void runTest(ClientGameTestContext context) {
		game = context;
		try (McpClient client = new McpClient()) {
			mcp = client;
			WalkTests walking = new WalkTests();
			CompletableFuture<McpClient.Result> unfinished;
			CompletableFuture<McpClient.Result> lastMoment;
			try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
				world = singleplayer;
				world.getConnection().waitForChunksRender();
				command("gamemode survival @a");
				walking.run();
				new SightTests().run();
				new PackTests().run();
				new KeyTests().run();
				new ActionTests().run();
				new SurvivalTests().run();
				command("tp @a 5.5 -60 7.5 0 0");
				game.waitTicks(10);
				unfinished = walking.walkFar();
				lastMoment = mcp.call("status", "{}");
			}
			check(await(unfinished).error(), unfinished);
			await(lastMoment);
			check(Files.exists(SOCKET), "the socket should exist while the game runs");
			System.out.println("PASSED leaving the world ends the walk");
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
		System.out.println("ALL GAME TESTS PASSED");
	}
}
