package minecraftmcp;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;

/** Building, using, eating, fighting and handling items. */
class SurvivalTests extends GameSuite {
	void run() {
		test("place builds a stack with an item from the backpack", this::builds);
		test("place steps aside when standing on the spot", this::stepsAside);
		test("place needs a seen neighbour", this::placeNeedsSight);
		test("use opens a chest and move_item takes from it", this::usesChest);
		test("use works a tool on a block", this::tillsGround);
		test("a furnace can be loaded and emptied", this::smelts);
		test("use fills a bucket from water", this::fillsBucket);
		test("use_item eats", this::eats);
		test("taking over stops eating", this::takeoverStopsEating);
		test("attack kills a seen creature and collects the drop", this::hunts);
		test("attack refuses creatures out of sight", this::noBlindAttacks);
		test("move_item wears armor and throws things out", this::equips);
		test("respawn brings the player back", this::respawns);
		command("clear @a");
		command("kill @e[type=item]");
	}

	private void builds() {
		command("clear @a");
		command("item replace entity @a inventory.5 with cobblestone 5");
		game.waitTicks(10);
		call("look", "{\"direction\":\"south\"}");
		JsonObject reply = finish("place", "{\"item\":\"cobblestone\",\"blocks\":[[5,-60,10],[5,-59,10]]}");
		check(reply.get("placed").getAsInt() == 2, reply);
		check(blockAt(5, -59, 10).equals("minecraft:cobblestone"), blockAt(5, -59, 10));
		command("fill 5 -60 10 5 -59 10 air");
	}

	private void stepsAside() {
		command("clear @a");
		command("give @a cobblestone 2");
		game.waitTicks(10);
		call("look", "{\"direction\":\"down\"}");
		JsonObject reply = finish("place", "{\"item\":\"cobblestone\",\"blocks\":[[5,-60,7]]}");
		check(reply.get("placed").getAsInt() == 1, reply);
		command("setblock 5 -60 7 air");
	}

	private void placeNeedsSight() {
		command("clear @a");
		command("give @a cobblestone 2");
		String reply = finish("place", "{\"item\":\"cobblestone\",\"blocks\":[[5,-30,7]]}").toString();
		check(reply.contains("\"placed\":0") && reply.contains("seen"), reply);
	}

	private void usesChest() {
		command("clear @a");
		command("setblock 5 -60 9 chest");
		command("item replace block 5 -60 9 container.0 with diamond 3");
		game.waitTicks(10);
		call("look", "{}");
		JsonObject reply = finish("use", "{\"x\":5,\"y\":-60,\"z\":9}");
		check(reply.get("menu_open").getAsBoolean(), reply);
		check(call("screen", "{}").text().contains("minecraft:diamond"), "not shown");
		call("move_item", "{\"from\":0}");
		game.waitTicks(10);
		check(count("minecraft:diamond") == 3, call("inventory", "{}").text());
		call("close_screen", "{}");
		command("setblock 5 -60 9 air");
	}

	private void tillsGround() {
		command("setblock 5 -61 9 grass_block");
		command("clear @a");
		command("give @a wooden_hoe");
		game.waitTicks(10);
		call("look", "{}");
		finish("use", "{\"x\":5,\"y\":-61,\"z\":9,\"item\":\"wooden_hoe\"}");
		check(blockAt(5, -61, 9).equals("minecraft:farmland"), blockAt(5, -61, 9));
		command("setblock 5 -61 9 grass_block");
	}

	private void smelts() {
		command("clear @a");
		command("give @a raw_iron 3");
		command("give @a coal 5");
		command("setblock 5 -60 9 furnace");
		game.waitTicks(10);
		call("look", "{}");
		finish("use", "{\"x\":5,\"y\":-60,\"z\":9}");
		call("move_item", "{\"from\":" + slotOf("raw_iron") + "}");
		game.waitTicks(5);
		call("move_item", "{\"from\":" + slotOf("coal") + ",\"to\":1,\"count\":1}");
		game.waitTicks(20 * 35);
		call("move_item", "{\"from\":2}");
		game.waitTicks(10);
		call("close_screen", "{}");
		game.waitTicks(10);
		check(count("minecraft:iron_ingot") == 3 && count("minecraft:coal") == 4, call("inventory", "{}").text());
		command("setblock 5 -60 9 air");
	}

	private void fillsBucket() {
		command("clear @a");
		command("give @a bucket");
		command("setblock 5 -61 9 water");
		game.waitTicks(10);
		call("look", "{}");
		finish("use", "{\"x\":5,\"y\":-61,\"z\":9,\"item\":\"bucket\"}");
		check(count("minecraft:water_bucket") == 1, call("inventory", "{}").text());
		command("setblock 5 -61 9 grass_block");
	}

	/** The menu_slot holding this item in the open menu. */
	private int slotOf(String item) {
		for (var entry : call("screen", "{}").json().getAsJsonObject("screen").getAsJsonArray("items")) {
			if (entry.getAsJsonObject().get("item").getAsString().equals("minecraft:" + item)) {
				return entry.getAsJsonObject().get("menu_slot").getAsInt();
			}
		}
		throw new AssertionError("no " + item + " in the menu");
	}

	private void eats() {
		command("clear @a");
		command("give @a bread 2");
		command("effect give @a hunger 2 200");
		game.waitTicks(60);
		JsonObject reply = finish("use_item", "{\"item\":\"bread\"}");
		check(reply.get("result").getAsString().equals("done"), reply);
		check(count("minecraft:bread") == 1, call("inventory", "{}").text());
	}

	private void takeoverStopsEating() {
		command("clear @a");
		command("give @a bread 1");
		command("effect give @a hunger 2 200");
		game.waitTicks(60);
		var eating = mcp.call("use_item", "{\"item\":\"bread\"}");
		game.waitTicks(10);
		game.getInput().pressKey(InputConstants.KEY_K);
		check(result(eating).equals("user took over"), eating.join());
		game.waitTicks(40);
		check(!game.computeOnClient(client -> client.options.keyUse.isDown()), "still pressing");
		check(count("minecraft:bread") == 1, "kept eating");
		game.getInput().pressKey(InputConstants.KEY_K);
	}

	private void hunts() {
		command("clear @a");
		command("give @a diamond_sword");
		command("summon pig 5.5 -60 14.5 {NoAI:1b}");
		game.waitTicks(10);
		JsonObject reply = finish("attack", "{\"id\":" + seen("minecraft:pig") + "}");
		check(reply.get("killed").getAsBoolean(), reply);
		check(count("minecraft:porkchop") > 0, call("inventory", "{}").text());
	}

	private void noBlindAttacks() {
		command("summon pig 5.5 -60 14.5 {NoAI:1b}");
		game.waitTicks(10);
		int pig = seen("minecraft:pig");
		command("fill 0 -60 11 10 -56 11 stone");
		game.waitTicks(5);
		McpClient.Result reply = call("attack", "{\"id\":" + pig + "}");
		command("fill 0 -60 11 10 -56 11 air");
		command("tp @e[type=pig] 0 -200 0");
		check(reply.error(), reply);
	}

	private void equips() {
		command("clear @a");
		command("give @a iron_helmet");
		command("give @a dirt 10");
		game.waitTicks(10);
		call("move_item", "{\"from\":0}");
		call("move_item", "{\"from\":1,\"to\":\"drop\",\"count\":4}");
		game.waitTicks(10);
		check(call("status", "{}").json().get("armor").getAsInt() == 2, call("status", "{}").text());
		check(count("minecraft:dirt") == 6, call("inventory", "{}").text());
		command("kill @e[type=item]");
	}

	private void respawns() {
		command("kill @a");
		game.waitTicks(20);
		call("respawn", "{}");
		game.waitTicks(40);
		check(call("status", "{}").json().get("health").getAsInt() == 20, call("status", "{}").text());
	}

	private int seen(String type) {
		for (var entity : call("look", "{}").json().getAsJsonArray("entities")) {
			if (entity.getAsJsonObject().get("type").getAsString().equals(type)) {
				return entity.getAsJsonObject().get("id").getAsInt();
			}
		}
		throw new AssertionError("no " + type + " in view");
	}

	private String blockAt(int x, int y, int z) {
		return world.getServer().computeOnServer(server ->
				BuiltInRegistries.BLOCK.getKey(server.overworld().getBlockState(new BlockPos(x, y, z)).getBlock()).toString());
	}
}
