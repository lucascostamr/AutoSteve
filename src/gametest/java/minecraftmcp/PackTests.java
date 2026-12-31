package minecraftmcp;

import com.google.gson.JsonObject;

/** What the model can learn about the installed modpack and the player's own items. */
class PackTests extends GameSuite {
	void run() {
		test("mods lists what is installed", this::listsMods);
		test("keys shows the player's controls", this::showsKeys);
		test("inventory and item_info show the player's items", this::showsItems);
	}

	private void listsMods() {
		String all = call("mods", "{}").text();
		check(all.contains("\"baritone\"") && all.contains("\"minecraft-mcp\""), all);
		check(!all.contains("fabric-rendering"), "lists the insides of mods: " + all);
		String found = call("mods", "{\"query\":\"pathfind\"}").text() + call("mods", "{\"query\":\"baritone\"}").text();
		check(found.contains("\"baritone\"") && !found.contains("\"minecraft-mcp\""), found);
	}

	private void showsKeys() {
		JsonObject jump = call("keys", "{\"query\":\"jump\"}").json().getAsJsonArray("keys").get(0).getAsJsonObject();
		check(jump.get("id").getAsString().equals("key.jump") && jump.get("key").getAsString().equals("Space"), jump);
		String modded = call("keys", "{\"query\":\"hand over\"}").text();
		check(modded.contains("key.minecraft-mcp.control") && modded.contains("\"K\""), modded);
	}

	private void showsItems() {
		command("clear @a");
		command("give @a diamond_sword");
		command("give @a oak_log 3");
		game.waitTicks(10);
		String inventory = call("inventory", "{}").text();
		check(inventory.contains("\"slot\":0,\"item\":\"minecraft:diamond_sword\""), inventory);
		check(inventory.contains("\"item\":\"minecraft:oak_log\",\"name\":\"Oak Log\",\"count\":3"), inventory);
		String tooltip = call("item_info", "{\"slot\":0}").text();
		check(tooltip.contains("Attack Damage"), tooltip);
		check(call("item_info", "{\"slot\":20}").error(), "described an empty slot");
		command("clear @a");
	}
}
