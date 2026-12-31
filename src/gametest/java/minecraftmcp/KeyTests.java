package minecraftmcp;

import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.nio.file.Files;
import net.fabricmc.loader.api.FabricLoader;

/** The model reads open menus, and presses only the keys the user approved in the game. */
class KeyTests extends GameSuite {
	private static final String INVENTORY = "{\"id\":\"key.inventory\"}";

	void run() {
		mcpkeys("deny key.inventory"); // approvals are saved, and the test game directory is reused
		test("keys need the user's approval", this::needsApproval);
		test("an approved key opens a menu that can be read and closed", this::pressReadClose);
		test("some keys can never be approved", this::someKeysAreNeverPressed);
		test("pressing keys needs control", this::needsControl);
		test("a toggled key is not left pressed", this::toggleKeysAreRestored);
		mcpkeys("deny key.inventory");
	}

	private void needsApproval() {
		McpClient.Result refused = call("press_key", INVENTORY);
		check(refused.error() && refused.text().contains("/mcpkeys allow key.inventory"), refused);
		check(call("screen", "{}").json().get("screen").isJsonNull(), "something opened");
	}

	private void pressReadClose() {
		mcpkeys("allow key.inventory");
		check(call("keys", "{\"query\":\"key.inventory\"}").text().contains("\"approved\":true"), "not marked");
		check(saved().contains("key.inventory"), saved());
		command("clear @a");
		command("give @a apple 2");
		game.waitTicks(5);
		check(!call("press_key", INVENTORY).error(), "not pressed");
		game.waitTicks(5);
		String screen = call("screen", "{}").text();
		check(screen.contains("\"title_untrusted\"") && screen.contains("minecraft:apple"), screen);
		check(call("press_key", INVENTORY).error(), "pressed with a menu open");
		check(!call("close_screen", "{}").error(), "not closed");
		check(call("screen", "{}").json().get("screen").isJsonNull(), "still open");
		command("clear @a");
	}

	private void someKeysAreNeverPressed() {
		for (String id : new String[] {"key.forward", "key.chat", "key.command", "key.minecraft-mcp.control"}) {
			mcpkeys("allow " + id);
			check(call("press_key", "{\"id\":\"" + id + "\"}").error(), id);
			check(!saved().contains(id), saved());
		}
	}

	private void needsControl() {
		mcpkeys("allow key.inventory");
		game.getInput().pressKey(InputConstants.KEY_K);
		McpClient.Result refused = call("press_key", INVENTORY);
		check(refused.error() && refused.text().contains("control"), refused);
		check(call("close_screen", "{}").error(), "closed without control");
		game.getInput().pressKey(InputConstants.KEY_K);
	}

	private void toggleKeysAreRestored() {
		mcpkeys("allow key.attack");
		game.runOnClient(client -> client.options.toggleAttack().set(true));
		check(!call("press_key", "{\"id\":\"key.attack\"}").error(), "not pressed");
		game.waitTicks(10);
		check(!game.computeOnClient(client -> client.options.keyAttack.isDown()), "attack stayed down");
		game.runOnClient(client -> client.options.toggleAttack().set(false));
		mcpkeys("deny key.attack");
	}

	/** Typed by the user in the game. The model has no way to send commands. */
	private void mcpkeys(String arguments) {
		game.runOnClient(client -> client.player.connection.sendCommand("mcpkeys " + arguments));
		game.waitTicks(2);
	}

	private String saved() {
		try {
			return Files.readString(FabricLoader.getInstance().getConfigDir().resolve("minecraft-mcp-keys.txt"));
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}
}
