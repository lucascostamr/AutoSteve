package minecraftmcp;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;

@SuppressWarnings("UnstableApiUsage")
public class PlayGameTest implements FabricClientGameTest {
	private static final Path SOCKET = Path.of(System.getenv("XDG_RUNTIME_DIR"), "minecraft-mcp.sock");
	private static final String FAR = "{\"x\":60,\"y\":-60,\"z\":7}";

	private ClientGameTestContext game;
	private TestSingleplayerContext world;
	private McpClient mcp;

	@Override
	public void runTest(ClientGameTestContext context) {
		game = context;
		try (McpClient client = new McpClient()) {
			mcp = client;
			CompletableFuture<McpClient.Result> unfinished;
			CompletableFuture<McpClient.Result> lastMoment;
			try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
				world = singleplayer;
				world.getConnection().waitForChunksRender();
				world.getServer().runCommand("gamemode survival @a");
				test("status describes the player", this::statusDescribesThePlayer);
				test("the user has to hand over control first", this::userHandsOverControl);
				test("go_to walks to the target", this::goToWalksToTheTarget);
				test("stop ends the walk", this::stopEndsTheWalk);
				test("a movement key gives control back to the user", this::movementKeyTakesOver);
				test("the control key ends the walk", this::controlKeyEndsTheWalk);
				test("damage ends the walk", this::damageEndsTheWalk);
				test("a long walk reports back and can be continued", this::longWalkReportsBack);
				test("a walk that ends unattended is still reported", this::unattendedEndIsReported);
				test("a movement key takes over between walks too", this::movementKeyTakesOverBetweenWalks);
				test("switching windows only pauses the game for the user", this::switchingWindowsPausesOnlyForUser);
				test("sneaking does not take over", this::sneakingDoesNotTakeOver);
				test("go_to answers in a minecart", this::answersInMinecart);
				test("impossible coordinates are refused", this::refusesImpossibleCoordinates);
				test("cancelling the call ends the walk", this::cancellingEndsTheWalk);
				test("digging only happens when allowed", this::digsOnlyWhenAllowed);
				test("a dead player does not walk", this::deadPlayerDoesNotWalk);
				world.getServer().runCommand("tp @a 5.5 -60 7.5 0 0");
				game.waitTicks(10);
				unfinished = walkFar();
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

	private void test(String name, Runnable body) {
		world.getServer().runCommand("tp @a 5.5 -60 7.5 0 0");
		game.waitTicks(10);
		body.run();
		System.out.println("PASSED " + name);
	}

	private void statusDescribesThePlayer() {
		JsonObject status = call("status", "{}").json();
		check(status.toString().contains("\"position\":{\"x\":5,\"y\":-60,\"z\":7}"), status);
		check(status.get("health").getAsInt() == 20 && status.get("food").getAsInt() == 20, status);
		check(status.get("dimension").getAsString().equals("minecraft:overworld"), status);
		check(status.get("action").isJsonNull(), status);
	}

	private void userHandsOverControl() {
		McpClient.Result refused = call("go_to", FAR);
		check(refused.error() && refused.text().contains("press K"), refused);
		checkStandingStill();
		game.getInput().pressKey(InputConstants.KEY_K);
		check(call("status", "{}").json().get("control").getAsString().equals("model"), "still paused");
	}

	private void goToWalksToTheTarget() {
		JsonObject reply = call("go_to", "{\"x\":15,\"y\":-60,\"z\":7}").json();
		check(reply.get("result").getAsString().equals("arrived"), reply);
		check(reply.toString().contains("\"position\":{\"x\":15,\"y\":-60,\"z\":7}"), reply);
	}

	private void stopEndsTheWalk() {
		CompletableFuture<McpClient.Result> walk = walkFar();
		JsonObject reply = call("stop", "{}").json();
		check(reply.get("result").getAsString().equals("stopped"), reply);
		check(await(walk).json().get("result").getAsString().equals("stopped"), walk);
		checkStandingStill();
	}

	private void movementKeyTakesOver() {
		CompletableFuture<McpClient.Result> walk = walkFar();
		game.getInput().holdKeyFor(options -> options.keyLeft, 3);
		check(result(walk).equals("user took over"), walk);
		checkStandingStill();
		check(call("go_to", FAR).error(), "moved without permission");
		game.getInput().pressKey(InputConstants.KEY_K);
	}

	private void controlKeyEndsTheWalk() {
		CompletableFuture<McpClient.Result> walk = walkFar();
		game.getInput().pressKey(InputConstants.KEY_K);
		check(result(walk).equals("user took over"), walk);
		checkStandingStill();
		game.getInput().pressKey(InputConstants.KEY_K);
	}

	private void damageEndsTheWalk() {
		CompletableFuture<McpClient.Result> walk = walkFar();
		world.getServer().runCommand("damage @p 4");
		check(result(walk).equals("took damage"), walk);
		checkStandingStill();
		world.getServer().runCommand("effect give @a instant_health 1 5");
	}

	private void longWalkReportsBack() {
		String target = "{\"x\":300,\"y\":-60,\"z\":7}";
		check(result(mcp.call("go_to", target)).equals("still walking"), "no report");
		double before = game.computeOnClient(client -> client.player.getX());
		check(result(mcp.call("go_to", target)).equals("still walking"), "no second report");
		double after = game.computeOnClient(client -> client.player.getX());
		check(after > before + 5, "did not continue: " + before + " to " + after);
		call("stop", "{}");
	}

	private void unattendedEndIsReported() {
		String target = "{\"x\":300,\"y\":-60,\"z\":7}";
		check(result(mcp.call("go_to", target)).equals("still walking"), "ended early");
		world.getServer().runCommand("damage @p 4");
		game.waitTicks(20);
		check(result(mcp.call("go_to", target)).equals("took damage"), "the damage was not reported");
		checkStandingStill();

		check(result(mcp.call("go_to", target)).equals("still walking"), "ended early");
		world.getServer().runCommand("damage @p 4");
		game.waitTicks(20);
		call("stop", "{}");
		check(result(mcp.call("go_to", target)).equals("still walking"), "stop should forget the old walk");
		call("stop", "{}");
		world.getServer().runCommand("effect give @a instant_health 1 5");
	}

	private void movementKeyTakesOverBetweenWalks() {
		game.getInput().holdKeyFor(options -> options.keyLeft, 3);
		check(call("go_to", FAR).error(), "moved without permission");
		game.getInput().pressKey(InputConstants.KEY_K);
	}

	private void switchingWindowsPausesOnlyForUser() {
		CompletableFuture<McpClient.Result> walk = walkFar();
		setWindowFocused(false);
		waitLongerThanThePauseDelay();
		check(!game.computeOnClient(Minecraft::isPaused), "paused while the model plays");
		check(call("stop", "{}").json().getAsJsonObject("position").get("x").getAsInt() > 9, "did not keep walking");
		await(walk);

		game.getInput().pressKey(InputConstants.KEY_K);
		waitLongerThanThePauseDelay();
		check(game.computeOnClient(Minecraft::isPaused), "should pause for the user");

		setWindowFocused(true);
		game.setScreen(() -> null);
		game.getInput().pressKey(InputConstants.KEY_K);
		game.waitTicks(2);
	}

	/** Minecraft pauses half a second (real time, not ticks) after losing the focus. */
	private void waitLongerThanThePauseDelay() {
		long start = System.nanoTime();
		game.waitFor(client -> System.nanoTime() - start > 1_500_000_000L, ClientGameTestContext.NO_TIMEOUT);
	}

	private void setWindowFocused(boolean focused) {
		game.runOnClient(client -> {
			try {
				Field field = Window.class.getDeclaredField("focused");
				field.setAccessible(true);
				field.setBoolean(client.getWindow(), focused);
			} catch (ReflectiveOperationException e) {
				throw new AssertionError(e);
			}
		});
	}

	private void sneakingDoesNotTakeOver() {
		game.getInput().holdKey(options -> options.keyShift);
		check(result(mcp.call("go_to", "{\"x\":8,\"y\":-60,\"z\":7}")).equals("arrived"), "did not arrive");
		game.getInput().releaseKey(options -> options.keyShift);
	}

	private void answersInMinecart() {
		world.getServer().runCommand("summon minecart 5.5 -60 7.5");
		world.getServer().runCommand("ride @p mount @e[type=minecart,limit=1]");
		game.waitTicks(10);
		check(game.computeOnClient(client -> client.player.isPassenger()), "not in the minecart");
		String here = call("status", "{}").json().get("position").toString();
		check(result(mcp.call("go_to", here)).equals("arrived"), "did not arrive");
		world.getServer().runCommand("kill @e[type=minecart]");
	}

	private void refusesImpossibleCoordinates() {
		McpClient.Result reply = call("go_to", "{\"x\":3000000000,\"y\":-60,\"z\":7}");
		check(reply.error() && reply.text().contains("Invalid arguments"), reply);
	}

	private void deadPlayerDoesNotWalk() {
		world.getServer().runCommand("kill @p");
		game.waitFor(client -> client.player.isDeadOrDying());
		McpClient.Result reply = call("go_to", FAR);
		check(reply.error() && reply.text().contains("dead"), reply);
		game.runOnClient(client -> client.player.respawn());
		game.waitFor(client -> !client.player.isDeadOrDying() && client.gui.screen() == null);
	}

	private void cancellingEndsTheWalk() {
		walkFar();
		mcp.cancelLast();
		checkStandingStill();
		check(call("status", "{}").json().get("action").isJsonNull(), "still walking");
	}

	private void digsOnlyWhenAllowed() {
		world.getServer().runCommand("fill 4 -61 6 6 -57 8 dirt hollow");
		game.waitTicks(10);
		check(result(mcp.call("go_to", "{\"x\":9,\"y\":-60,\"z\":7}")).equals("no route found"), "found a way out");
		check(result(mcp.call("go_to", "{\"x\":9,\"y\":-60,\"z\":7,\"allow_digging\":true}")).equals("arrived"), "stuck");
		world.getServer().runCommand("fill 4 -60 6 6 -57 8 air");
	}

	/** Starts a walk too long to finish during a test and waits until the player is moving. */
	private CompletableFuture<McpClient.Result> walkFar() {
		CompletableFuture<McpClient.Result> reply = mcp.call("go_to", FAR);
		game.waitFor(client -> client.player.getX() > 7 || reply.isDone(), 20 * 15);
		check(!reply.isDone(), reply);
		return reply;
	}

	private String result(CompletableFuture<McpClient.Result> reply) {
		return await(reply).json().get("result").getAsString();
	}

	private void checkStandingStill() {
		game.waitTicks(20);
		double before = game.computeOnClient(client -> client.player.getX());
		game.waitTicks(20);
		double after = game.computeOnClient(client -> client.player.getX());
		check(before == after, "still moving from " + before + " to " + after);
	}

	/** The game only ticks while the test waits, so replies must be awaited tick by tick. */
	private McpClient.Result call(String tool, String arguments) {
		return await(mcp.call(tool, arguments));
	}

	private McpClient.Result await(CompletableFuture<McpClient.Result> reply) {
		game.waitFor(client -> reply.isDone(), 20 * 30);
		return reply.join();
	}

	private static void check(boolean condition, Object actual) {
		if (!condition) {
			throw new AssertionError("Unexpected: " + actual);
		}
	}
}
