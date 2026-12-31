package minecraftmcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

/** The only way in for the model. Anything not listed here is refused. */
final class Tools {
	private final Pilot pilot;
	private final Eyes eyes;
	private final Pack pack;
	private final Keys keys;
	private final Menus menus;
	private final KeyMapping controlKey;
	private final Minecraft client;
	/** Not the client's own task queue: that one is emptied when a world closes, which would leave calls unanswered. */
	private final Queue<Runnable> calls = new ConcurrentLinkedQueue<>();

	Tools(Pilot pilot, Eyes eyes, Keys keys, KeyMapping controlKey, Minecraft client) {
		this.eyes = eyes;
		this.keys = keys;
		this.pack = new Pack(client, keys);
		this.menus = new Menus(client);
		this.controlKey = controlKey;
		this.pilot = pilot;
		this.client = client;
	}

	/** Any thread. The call runs in the next tick, on the client thread, where all game state must be read. */
	CompletableFuture<JsonObject> call(String tool, JsonObject args) {
		return CompletableFuture.supplyAsync(() -> run(tool, args), calls::add).thenCompose(reply -> reply);
	}

	void tick() {
		eyes.forgetOtherWorlds();
		for (Runnable call = calls.poll(); call != null; call = calls.poll()) {
			call.run();
		}
	}

	private CompletableFuture<JsonObject> run(String tool, JsonObject args) {
		if (client.player == null) {
			return done(error("No world is open. Ask the user to join one."));
		}
		return switch (tool) {
			case "status" -> done(pilot.status());
			case "stop" -> done(pilot.stop());
			case "go_to" -> goTo(args);
			case "look" -> done(eyes.look(args.has("direction") ? args.get("direction").getAsString() : null));
			case "find" -> done(eyes.find(args.get("block").getAsString()));
			case "mods" -> done(pack.mods(text(args, "query")));
			case "keys" -> done(pack.keys(text(args, "query")));
			case "inventory" -> done(pack.inventory());
			case "item_info" -> done(pack.itemInfo(args.get("slot").getAsInt()));
			case "screen" -> done(menus.read());
			case "close_screen" -> done(pilot.userInControl() ? notInControl() : menus.close());
			case "press_key" -> done(pressKey(text(args, "id")));
			case "mine" -> mine(args);
			case "craft" -> craft(args);
			default -> done(error("Unknown tool."));
		};
	}

	/** @return why the player cannot act now, or null */
	private JsonObject cannotAct() {
		if (pilot.userInControl()) {
			return notInControl();
		}
		return client.player.isDeadOrDying() ? error("You are dead. Ask the user to respawn.") : null;
	}

	private CompletableFuture<JsonObject> mine(JsonObject args) {
		JsonObject refusal = cannotAct();
		if (refusal != null) {
			return done(refusal);
		}
		List<BlockPos> blocks = new ArrayList<>();
		for (JsonElement element : args.getAsJsonArray("blocks")) {
			JsonArray xyz = element.getAsJsonArray();
			BlockPos pos = new BlockPos(xyz.get(0).getAsBigDecimal().intValueExact(), xyz.get(1).getAsBigDecimal().intValueExact(),
					xyz.get(2).getAsBigDecimal().intValueExact());
			blocks.add(pos);
		}
		if (blocks.isEmpty() || blocks.size() > 32) {
			return done(error("Give between 1 and 32 blocks."));
		}
		boolean digging = flag(args, "allow_digging");
		// Asked again, the blocks already broken are no longer remembered, so this comes before checking them.
		CompletableFuture<JsonObject> same = pilot.resume(MineTask.key(blocks, digging));
		if (same != null) {
			return same;
		}
		for (BlockPos pos : blocks) {
			if (!eyes.remembers(pos)) {
				return done(error("Only blocks seen with look can be mined, and nothing was seen at " + pos.toShortString() + "."));
			}
		}
		return pilot.run(new MineTask(blocks, digging));
	}

	private CompletableFuture<JsonObject> craft(JsonObject args) {
		JsonObject refusal = cannotAct();
		if (refusal != null) {
			return done(refusal);
		}
		int count = args.has("count") ? args.get("count").getAsInt() : 1;
		String item = text(args, "item");
		String id = item.contains(":") ? item : "minecraft:" + item;
		// Asked again, the ingredients may be used up already, so this comes before planning.
		CompletableFuture<JsonObject> same = pilot.resume(CraftTask.key(id, count));
		if (same != null) {
			return same;
		}
		Object plan = Crafting.plan(client, eyes, id, count);
		return plan instanceof Task task ? pilot.run(task) : done(error((String) plan));
	}

	private CompletableFuture<JsonObject> goTo(JsonObject args) {
		JsonObject refusal = cannotAct();
		if (refusal != null) {
			return done(refusal);
		}
		BlockPos target = new BlockPos(coordinate(args, "x"), coordinate(args, "y"), coordinate(args, "z"));
		return pilot.run(new WalkTask(target, flag(args, "allow_digging")));
	}

	private JsonObject notInControl() {
		return error("The user is in control. Ask them to press " + controlKey.getTranslatedKeyMessage().getString()
				+ " in the game to hand over.");
	}

	private JsonObject pressKey(String id) {
		if (pilot.userInControl()) {
			return notInControl();
		}
		String refusal = keys.press(id);
		if (refusal != null) {
			return error(refusal);
		}
		JsonObject reply = new JsonObject();
		reply.addProperty("pressed", id);
		return reply;
	}

	/** An optional argument: empty when left out. */
	private static String text(JsonObject args, String name) {
		return args.has(name) ? args.get(name).getAsString() : "";
	}

	private static boolean flag(JsonObject args, String name) {
		return args.has(name) && args.get(name).getAsBoolean();
	}

	/** getAsInt would silently wrap numbers that are too large. */
	private static int coordinate(JsonObject args, String axis) {
		return args.get(axis).getAsBigDecimal().intValueExact();
	}

	private static CompletableFuture<JsonObject> done(JsonObject reply) {
		return CompletableFuture.completedFuture(reply);
	}

	static JsonObject error(String message) {
		JsonObject reply = new JsonObject();
		reply.addProperty("error", message);
		return reply;
	}
}
