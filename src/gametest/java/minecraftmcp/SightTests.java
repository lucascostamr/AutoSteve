package minecraftmcp;

import com.google.gson.JsonObject;

/** The model may only learn what the player could see. */
class SightTests extends GameSuite {
	private static final String WALL = "0 -60 11 10 -56 11";

	void run() {
		test("look reports the blocks and creatures in view", this::reportsWhatIsInView);
		test("hidden blocks and creatures stay hidden", this::hiddenThingsStayHidden);
		test("what is behind you is only seen when looking there", this::behindNeedsLookingThere);
		test("glass can be seen through", this::glassIsSeenThrough);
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
