package autosteve;

import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Block;
import net.minecraft.core.BlockPos;
import com.google.gson.JsonObject;

/** The model may only learn what the player could see. */
class SightTests extends GameSuite {
	private static final String WALL = "0 -60 11 10 -56 11";

	void run() {
		test("look reports the blocks and creatures in view", this::reportsWhatIsInView);
		test("hidden blocks and creatures stay hidden", this::hiddenThingsStayHidden);
		test("what is behind you is only seen when looking there", this::behindNeedsLookingThere);
		test("glass can be seen through", this::glassIsSeenThrough);
		test("snow layers and paintings hide what is behind them", this::thinThingsHideThings);
		test("creatures are seen as far as the game shows them", this::farCreaturesAreSeen);
		test("solid blocks with see-through rules in the game still hide", this::oddBlocksHideThings);
		test("unlit blocks are only reported as dark", this::darkBlocksAreNotNamed);
	}

	private void reportsWhatIsInView() {
		command("setblock 5 -59 12 diamond_block");
		command("summon cow 7.5 -60 13.5 {NoAI:1b}");
		game.waitTicks(10);
		JsonObject view = call("look", "{}").json();
		check(view.get("facing").getAsString().equals("south"), view);
		check(view.getAsJsonObject("blocks").has("minecraft:diamond_block"), view);
		check(view.getAsJsonObject("blocks").has("minecraft:grass_block"), view);
		check(view.toString().contains("[5,-59,12]"), view);
		check(view.get("entities").toString().contains("minecraft:cow"), view);
		command("setblock 5 -59 12 air");
		command("tp @e[type=cow] 0 -200 0");
	}

	private void hiddenThingsStayHidden() {
		command("fill " + WALL + " stone");
		command("setblock 5 -59 13 diamond_ore");
		command("setblock 5 -62 9 emerald_ore");
		command("summon pig 8.5 -60 15.5 {NoAI:1b}");
		game.waitTicks(20);
		String view = call("look", "{\"direction\":\"around\"}").text();
		check(!view.contains("diamond_ore") && !view.contains("emerald_ore") && !view.contains("minecraft:pig"), view);
		check(call("find", "{\"block\":\"diamond_ore\"}").json().getAsJsonArray("found").isEmpty(), "found a hidden block");

		command("fill " + WALL + " air");
		game.waitTicks(10);
		view = call("look", "{}").text();
		check(view.contains("minecraft:diamond_ore") && view.contains("minecraft:pig"), view);

		command("fill " + WALL + " stone");
		game.waitTicks(10);
		String remembered = call("find", "{\"block\":\"diamond_ore\"}").text();
		check(remembered.contains("[5,-59,13]"), remembered);

		command("setblock 5 -59 13 air");
		command("fill " + WALL + " air");
		game.waitTicks(10);
		call("look", "{}");
		check(call("find", "{\"block\":\"diamond_ore\"}").json().getAsJsonArray("found").isEmpty(), "remembers a block seen to be gone");
		command("setblock 5 -62 9 dirt");
		command("tp @e[type=pig] 0 -200 0");
	}

	private void behindNeedsLookingThere() {
		command("setblock 5 -59 2 gold_block");
		game.waitTicks(10);
		check(!call("look", "{}").text().contains("gold_block"), "saw behind");
		check(call("look", "{\"direction\":\"north\"}").text().contains("gold_block"), "did not see north");
		command("setblock 5 -59 2 air");
	}

	private void glassIsSeenThrough() {
		command("fill " + WALL + " glass");
		command("setblock 5 -59 13 lapis_block");
		game.waitTicks(10);
		String view = call("look", "{}").text();
		check(view.contains("minecraft:glass") && view.contains("minecraft:lapis_block"), view);
		command("fill " + WALL + " air");
		command("setblock 5 -59 13 air");
	}

	private void oddBlocksHideThings() {
		for (String wall : new String[] {"shulker_box", "iron_door", "powder_snow", "tinted_glass", "lava"}) {
			command("setblock 5 -59 13 ancient_debris");
			command("summon pig 7.5 -60 13.5 {NoAI:1b}");
			if (wall.equals("iron_door")) {
				ironDoors();
			} else {
				command("fill " + WALL + " " + wall);
			}
			game.waitTicks(5);
			String view = call("look", "{}").text();
			command("fill " + WALL + " air");
			command("tp @e[type=pig] 0 -200 0");
			command("setblock 5 -59 13 air");
			game.waitTicks(40);
			check(!view.contains("ancient_debris") && !view.contains("minecraft:pig"), wall + ": " + view);
		}
	}

	private void thinThingsHideThings() {
		command("setblock 5 -61 11 ancient_debris");
		command("setblock 5 -60 11 snow");
		game.waitTicks(5);
		String view = call("look", "{}").text();
		command("setblock 5 -60 11 air");
		command("setblock 5 -61 11 grass_block");
		check(!view.contains("ancient_debris"), "through snow: " + view);

		command("fill " + WALL + " stone");
		command("setblock 5 -59 11 air");
		command("setblock 5 -59 12 ancient_debris");
		command("summon painting 5 -59 10 {facing:2b,variant:\"minecraft:kebab\"}");
		game.waitTicks(10);
		view = call("look", "{}").text();
		command("kill @e[type=painting]");
		command("fill " + WALL + " air");
		command("setblock 5 -59 12 air");
		check(!view.contains("ancient_debris"), "through a painting: " + view);
	}

	private void farCreaturesAreSeen() {
		int before = game.computeOnClient(client -> client.options.renderDistance().get());
		game.runOnClient(client -> client.options.renderDistance().set(8));
		game.waitTicks(40);
		command("summon villager 5.5 -60 67.5 {NoAI:1b}");
		game.waitTicks(40);
		String view = call("look", "{}").text();
		command("tp @e[type=villager] 0 -200 0");
		game.runOnClient(client -> client.options.renderDistance().set(before));
		check(view.contains("minecraft:villager"), view);
	}

	/** Both halves of a row of doors at once, without the updates that would break a lone half. */
	private void ironDoors() {
		world.getServer().computeOnServer(server -> {
			for (int x = 0; x <= 10; x++) {
				for (int y : new int[] {-60, -59, -58, -57}) {
					var half = y % 2 == 0 ? DoubleBlockHalf.LOWER : DoubleBlockHalf.UPPER;
					server.overworld().setBlock(new BlockPos(x, y, 11), Blocks.IRON_DOOR.defaultBlockState().setValue(DoorBlock.HALF, half),
							Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
				}
			}
			return null;
		});
		command("fill 0 -56 11 10 -56 11 stone");
	}

	private void darkBlocksAreNotNamed() {
		command("fill 1 -61 3 9 -55 11 deepslate hollow");
		game.waitTicks(60);
		JsonObject view = call("look", "{}").json();
		check(!view.getAsJsonObject("blocks").has("minecraft:deepslate") && view.get("dark_rays").getAsInt() > 0, view);
		command("setblock 5 -59 10 glowstone");
		game.waitTicks(40);
		view = call("look", "{}").json();
		check(view.getAsJsonObject("blocks").has("minecraft:deepslate"), view);
		command("fill 1 -60 3 9 -55 11 air");
	}
}
