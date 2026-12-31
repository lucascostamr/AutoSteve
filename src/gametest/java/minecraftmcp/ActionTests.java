package minecraftmcp;

import com.google.gson.JsonObject;

/** Mining and crafting, using only what the player has seen and unlocked. */
class ActionTests extends GameSuite {
	void run() {
		test("mine breaks seen blocks and picks up the drops", this::minesSeenBlocks);
		test("mine refuses blocks that were never seen", this::refusesUnseenBlocks);
		test("mine does not waste a block without the right tool", this::needsTheRightTool);
		test("taking over stops the mining", this::takeoverStopsMining);
		test("craft uses the inventory grid", this::craftsByHand);
		test("craft walks to a seen crafting table for big recipes", this::craftsAtTable);
		test("craft says why it cannot", this::explainsImpossibleCrafting);
		command("clear @a");
	}

	private void minesSeenBlocks() {
		command("clear @a");
		command("fill 5 -60 12 5 -59 12 oak_log");
		game.waitTicks(10);
		call("look", "{}");
		JsonObject reply = finish("mine", "{\"blocks\":[[5,-59,12],[5,-60,12]]}");
		check(reply.get("result").getAsString().equals("done") && reply.get("mined").getAsInt() == 2, reply);
		check(count("minecraft:oak_log") == 2, call("inventory", "{}").text());
	}

	private void refusesUnseenBlocks() {
		command("setblock 5 -62 12 diamond_ore");
		McpClient.Result reply = call("mine", "{\"blocks\":[[5,-62,12]],\"allow_digging\":true}");
		check(reply.error() && !reply.text().contains("diamond"), reply);
		command("setblock 5 -62 12 dirt");
	}

	private void needsTheRightTool() {
		command("clear @a");
		command("setblock 5 -60 10 stone");
		game.waitTicks(10);
		call("look", "{}");
		String reply = finish("mine", "{\"blocks\":[[5,-60,10]]}").toString();
		check(reply.contains("\"mined\":0") && reply.contains("tool"), reply);
		command("give @a wooden_pickaxe");
		game.waitTicks(5);
		reply = finish("mine", "{\"blocks\":[[5,-60,10]]}").toString();
		check(reply.contains("\"mined\":1"), reply);
		check(count("minecraft:cobblestone") == 1, call("inventory", "{}").text());
	}

	private void takeoverStopsMining() {
		command("clear @a");
		command("give @a diamond_pickaxe");
		command("setblock 5 -60 10 obsidian");
		game.waitTicks(10);
		call("look", "{}");
		var mining = mcp.call("mine", "{\"blocks\":[[5,-60,10]]}");
		game.waitTicks(40);
		game.getInput().holdKeyFor(options -> options.keyLeft, 3);
		check(result(mining).equals("user took over"), mining);
		game.waitTicks(200);
		check(call("look", "{}").text().contains("minecraft:obsidian"), "kept mining");
		game.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_K);
		command("setblock 5 -60 10 air");
	}

	private void craftsByHand() {
		command("clear @a");
		command("give @a oak_log 2");
		game.waitTicks(20);
		JsonObject reply = finish("craft", "{\"item\":\"oak_planks\",\"count\":8}");
		check(reply.get("result").getAsString().equals("done") && reply.get("made").getAsInt() == 8, reply);
		check(count("minecraft:oak_planks") == 8 && count("minecraft:oak_log") == 0, call("inventory", "{}").text());
	}

	private void craftsAtTable() {
		command("clear @a");
		command("give @a oak_planks 6");
		command("setblock 12 -60 7 crafting_table");
		game.waitTicks(20);
		call("look", "{\"direction\":\"east\"}");
		JsonObject reply = finish("craft", "{\"item\":\"oak_stairs\"}");
		check(reply.get("result").getAsString().equals("done"), reply);
		check(count("minecraft:oak_stairs") == 4, call("inventory", "{}").text());
		check(call("screen", "{}").json().get("screen").isJsonNull(), "left the table open");
		command("setblock 12 -60 7 air");
	}

	private void explainsImpossibleCrafting() {
		command("clear @a");
		game.waitTicks(10);
		check(call("craft", "{\"item\":\"oak_planks\"}").text().contains("missing ingredients"), "no ingredients");
		check(call("craft", "{\"item\":\"beacon\"}").text().contains("no unlocked recipe"), "unknown recipe");
	}

	/** Asks again while the answer is "still working", as the model is told to. */
	private JsonObject finish(String tool, String arguments) {
		JsonObject reply = call(tool, arguments).json();
		for (int again = 0; again < 10 && reply.has("result") && reply.get("result").getAsString().equals("still working"); again++) {
			reply = call(tool, arguments).json();
		}
		check(reply.has("result"), reply);
		return reply;
	}

	private int count(String item) {
		int total = 0;
		for (var entry : call("inventory", "{}").json().getAsJsonArray("items")) {
			if (entry.getAsJsonObject().get("item").getAsString().equals(item)) {
				total += entry.getAsJsonObject().get("count").getAsInt();
			}
		}
		return total;
	}
}
