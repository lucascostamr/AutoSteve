package autosteve;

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
		test("place does not put down something else while a chest is open", this::noWrongBlock);
		test("attack needs a creature look has reported", this::noGuessedIds);
		test("attack and use do not reach through glass", this::noHitsThroughGlass);
		test("move_item never leaves a stack on the cursor", this::nothingStaysOnCursor);
		test("eating under a chest does not open it", this::eatingOpensNothing);
		test("a hostile mob within reach is struck without being asked", this::defends);
		test("running low on air sends the player up", this::surfaces);
		test("under a ceiling the player swims back the way it came", this::swimsBack);
		test("self-defence does not sweep a villager", this::sparesBystanders);
		test("attack shoots a distant creature with a bow", this::shoots);
		test("the bow is not fired past someone who could be hit", this::sparesWhoIsInTheWay);
		test("taking over while the bow is drawn does not shoot", this::takeoverDoesNotShoot);
		test("opening a menu or the chat while the bow is drawn does not shoot", this::menusDoNotShoot);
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
		call("move_item", "{\"from\":1,\"drop\":true,\"count\":4}");
		game.waitTicks(10);
		check(call("status", "{}").json().get("armor").getAsInt() == 2, call("status", "{}").text());
		check(count("minecraft:dirt") == 6, call("inventory", "{}").text());
		command("kill @e[type=item]");
	}

	private void shoots() {
		rangeWithPig();
		JsonObject reply = finish("attack", "{\"id\":" + seen("minecraft:pig") + ",\"bow\":true}");
		check(reply.get("killed").getAsBoolean() && reply.get("arrows_shot").getAsInt() > 0, reply);
		command("kill @e[type=!player]");
	}

	private void sparesWhoIsInTheWay() {
		rangeWithPig();
		int pig = seen("minecraft:pig");
		command("summon villager 6.3 -60 20.5 {NoAI:1b}");
		game.waitTicks(10);
		JsonObject reply = finish("attack", "{\"id\":" + pig + ",\"bow\":true}");
		check(reply.get("arrows_shot").getAsInt() == 0 && reply.toString().contains("someone else"), reply);
		command("kill @e[type=!player]");
	}

	private void takeoverDoesNotShoot() {
		rangeWithPig();
		var shooting = mcp.call("attack", "{\"id\":" + seen("minecraft:pig") + ",\"bow\":true}");
		game.waitTicks(10);
		game.getInput().pressKey(InputConstants.KEY_K);
		check(result(shooting).equals("user took over"), shooting.join());
		game.waitTicks(40);
		check(count("minecraft:arrow") == 16, call("inventory", "{}").text());
		game.getInput().pressKey(InputConstants.KEY_K);
		command("kill @e[type=!player]");
	}

	private void menusDoNotShoot() {
		for (int key : new int[] {InputConstants.KEY_E, InputConstants.KEY_T}) {
			rangeWithPig();
			int slot = game.computeOnClient(client -> client.player.getInventory().getSelectedSlot());
			var shooting = mcp.call("attack", "{\"id\":" + seen("minecraft:pig") + ",\"bow\":true}");
			game.waitTicks(10);
			game.getInput().pressKey(key);
			check(result(shooting).startsWith("a menu is open"), shooting.join());
			game.waitTicks(40);
			check(count("minecraft:arrow") == 16, call("inventory", "{}").text());
			check(game.computeOnClient(client -> client.player.getInventory().getSelectedSlot()) == slot, "hand moved");
			game.getInput().pressKey(InputConstants.KEY_ESCAPE);
			command("kill @e[type=!player]");
		}
	}

	/** A pig well beyond arm's reach, and a bow in the backpack. */
	private void rangeWithPig() {
		command("clear @a");
		command("item replace entity @a inventory.2 with bow");
		command("item replace entity @a inventory.3 with arrow 16");
		command("tp @a 5.5 -60 7.5 0 0");
		command("summon pig 5.5 -60 30.5 {NoAI:1b}");
		game.waitTicks(20);
	}

	private void respawns() {
		command("kill @a");
		game.waitTicks(20);
		call("respawn", "{}");
		game.waitTicks(40);
		check(call("status", "{}").json().get("health").getAsInt() == 20, call("status", "{}").text());
	}

	private void defends() {
		command("difficulty easy");
		command("clear @a");
		command("summon husk 5.5 -60 9.5 {NoAI:1b}");
		game.waitTicks(5);
		check(call("status", "{}").json().getAsJsonArray("threats").size() == 1, call("status", "{}").text());
		game.waitTicks(40);
		float health = health("minecraft:husk");
		command("tp @e[type=husk] 0 -200 0");
		command("difficulty peaceful");
		check(health < 20, health);
	}

	private float health(String type) {
		return world.getServer().computeOnServer(server -> {
			for (var entity : server.overworld().getAllEntities()) {
				if (entity instanceof net.minecraft.world.entity.LivingEntity living && living.getY() > -100
						&& BuiltInRegistries.ENTITY_TYPE.getKey(living.getType()).toString().equals(type)) {
					return living.getHealth();
				}
			}
			return 0f;
		});
	}

	private void surfaces() {
		command("fill 4 -60 6 6 -57 8 glass");
		command("fill 5 -60 7 5 -57 7 water");
		game.waitTicks(20 * 25);
		int health = call("status", "{}").json().get("health").getAsInt();
		boolean under = game.computeOnClient(client -> client.player.isUnderWater());
		command("fill 4 -60 6 6 -57 8 air");
		check(health == 20 && !under, health + " " + under);
	}

	private void swimsBack() {
		command("fill 4 -61 6 6 -57 17 glass");
		command("fill 5 -60 7 5 -59 16 water");
		command("fill 5 -58 7 5 -57 7 air");
		game.waitTicks(10);
		for (double z = 8.5; z <= 15.5; z++) {
			command("tp @a 5.5 -60 " + z);
			game.waitTicks(5);
		}
		game.waitTicks(20 * 25);
		int health = call("status", "{}").json().get("health").getAsInt();
		boolean under = game.computeOnClient(client -> client.player.isUnderWater());
		command("fill 4 -60 6 6 -57 17 air");
		command("fill 4 -61 6 6 -61 17 grass_block");
		check(health == 20 && !under, health + " " + under);
	}

	private void sparesBystanders() {
		command("difficulty easy");
		command("clear @a");
		command("give @a diamond_sword");
		command("summon villager 6.3 -60 9.5 {NoAI:1b}");
		command("summon husk 5.5 -60 9.5 {NoAI:1b}");
		game.waitTicks(60);
		float husk = health("minecraft:husk");
		float villager = health("minecraft:villager");
		command("tp @e[type=husk] 0 -200 0");
		command("tp @e[type=villager] 0 -200 0");
		command("difficulty peaceful");
		check(husk < 20 && villager == 20, husk + " " + villager);
	}

	private void noWrongBlock() {
		command("clear @a");
		command("give @a tnt");
		command("item replace entity @a inventory.5 with cobblestone 2");
		command("setblock 5 -60 9 chest");
		game.waitTicks(10);
		call("look", "{}");
		finish("use", "{\"x\":5,\"y\":-60,\"z\":9}");
		String reply = finish("place", "{\"item\":\"cobblestone\",\"blocks\":[[4,-60,9]]}").toString();
		call("close_screen", "{}");
		check(blockAt(4, -60, 9).equals("minecraft:air") && reply.contains("menu is open"), reply + blockAt(4, -60, 9));
		command("setblock 5 -60 9 air");
	}

	private void noGuessedIds() {
		command("summon cow 5.5 -60 3.5 {NoAI:1b}");
		game.waitTicks(10);
		int cow = game.computeOnClient(client -> {
			for (var entity : client.level.entitiesForRendering()) {
				if (BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString().equals("minecraft:cow")) {
					return entity.getId();
				}
			}
			throw new AssertionError("no cow");
		});
		McpClient.Result reply = call("attack", "{\"id\":" + cow + "}");
		command("tp @e[type=cow] 0 -200 0");
		check(reply.error(), reply);
	}

	private void noHitsThroughGlass() {
		command("clear @a");
		command("fill 4 -61 8 6 -58 10 glass hollow");
		command("setblock 5 -61 9 grass_block");
		command("summon pig 5.5 -60 9.5 {NoAI:1b}");
		game.waitTicks(10);
		int pig = seen("minecraft:pig");
		var fight = mcp.call("attack", "{\"id\":" + pig + "}");
		game.waitTicks(20 * 5);
		call("stop", "{}");
		await(fight);
		float health = world.getServer().computeOnServer(server -> {
			for (var entity : server.overworld().getAllEntities()) {
				if (entity instanceof net.minecraft.world.entity.LivingEntity living
						&& BuiltInRegistries.ENTITY_TYPE.getKey(living.getType()).toString().equals("minecraft:pig")
						&& living.getY() > -100) {
					return living.getHealth();
				}
			}
			return 0f;
		});
		command("tp @e[type=pig] 0 -200 0");
		command("fill 4 -60 8 6 -58 10 air");
		command("fill 4 -61 8 6 -61 10 grass_block");
		check(health == 10, health);
	}

	private void nothingStaysOnCursor() {
		command("clear @a");
		command("give @a dirt 10");
		command("item replace entity @a armor.head with iron_helmet");
		game.waitTicks(10);
		check(call("move_item", "{\"from\":39,\"to\":0}").error(), "swapped a helmet with dirt");
		command("setblock 5 -60 9 furnace");
		command("item replace block 5 -60 9 container.2 with iron_ingot 5");
		game.waitTicks(10);
		call("look", "{}");
		finish("use", "{\"x\":5,\"y\":-60,\"z\":9}");
		check(call("move_item", "{\"from\":2,\"to\":10,\"count\":2}").error(), "split an output slot");
		check(game.computeOnClient(client -> client.player.containerMenu.getCarried().isEmpty()), "left on the cursor");
		call("close_screen", "{}");
		game.waitTicks(10);
		check(count("minecraft:dirt") == 10, call("inventory", "{}").text());
		command("setblock 5 -60 9 air");
	}

	private void eatingOpensNothing() {
		command("clear @a");
		command("give @a bread 2");
		command("setblock 5 -57 7 chest");
		command("effect give @a hunger 2 200");
		game.waitTicks(60);
		finish("use_item", "{\"item\":\"bread\"}");
		game.waitTicks(20);
		boolean open = game.computeOnClient(client -> client.gui.screen() != null);
		game.setScreen(() -> null);
		command("setblock 5 -57 7 air");
		check(!open, "opened the chest");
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
