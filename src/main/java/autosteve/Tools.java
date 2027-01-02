package autosteve;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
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

	/** The user turned the server off: whatever the model had is theirs again. Client thread only. */
	void takeBack() {
		if (client.player != null && !pilot.userInControl()) {
			pilot.toggleControl();
		}
	}

	void tick() {
		eyes.forgetOtherWorlds();
		menus.tick(pilot.userInControl());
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
			case "screenshot" -> done(menus.screenshot());
			case "click" -> click(args);
			case "press_key" -> done(pressKey(text(args, "id")));
			case "mine" -> mine(args);
			case "craft" -> craft(args);
			case "place" -> place(args);
			case "use" -> use(args);
			case "use_item" -> act(UseItemTask.key(id(args, "item")), () -> new UseItemTask(id(args, "item")));
			case "attack" -> attack(args);
			case "move_item" -> done(moveItem(args));
			case "respawn" -> done(respawn());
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
		List<BlockPos> blocks = positions(args.getAsJsonArray("blocks"));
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

	/** Continues the task with this key if it was already asked for, and otherwise makes and starts it. */
	private CompletableFuture<JsonObject> act(String key, Supplier<Object> plan) {
		JsonObject refusal = cannotAct();
		if (refusal != null) {
			return done(refusal);
		}
		CompletableFuture<JsonObject> same = pilot.resume(key);
		if (same != null) {
			return same;
		}
		Object next = plan.get();
		return next instanceof Task task ? pilot.run(task) : done(error((String) next));
	}

	private CompletableFuture<JsonObject> place(JsonObject args) {
		String item = id(args, "item");
		List<BlockPos> blocks = positions(args.getAsJsonArray("blocks"));
		boolean digging = flag(args, "allow_digging");
		return act(PlaceTask.key(item, blocks, digging), () -> blocks.isEmpty() || blocks.size() > 32
				? "Give between 1 and 32 blocks." : new PlaceTask(eyes, item, blocks, digging));
	}

	private CompletableFuture<JsonObject> use(JsonObject args) {
		String item = args.has("item") ? id(args, "item") : null;
		if (args.has("id")) {
			int id = args.get("id").getAsInt();
			return act(UseTask.key(null, id, item), () -> {
				Entity entity = client.level.getEntity(id);
				return entity == null || !eyes.hasReported(id) || !eyes.sees(entity)
						? "No creature with that id is in sight. Use look." : new UseTask(eyes, null, entity, item);
			});
		}
		BlockPos pos = new BlockPos(coordinate(args, "x"), coordinate(args, "y"), coordinate(args, "z"));
		return act(UseTask.key(pos, -1, item), () -> eyes.remembers(pos)
				? new UseTask(eyes, pos, null, item) : "Only blocks seen with look can be used.");
	}

	private CompletableFuture<JsonObject> attack(JsonObject args) {
		int id = args.get("id").getAsInt();
		boolean bow = flag(args, "bow");
		return act(bow ? ShootTask.key(id) : AttackTask.key(id), () -> {
			Entity entity = client.level.getEntity(id);
			if (!(entity instanceof LivingEntity living) || living.isDeadOrDying() || !eyes.hasReported(id) || !eyes.sees(living)) {
				return "No creature with that id is in sight. Use look.";
			}
			if (living instanceof Player) {
				return "Players are never attacked.";
			}
			return bow ? new ShootTask(eyes, living) : new AttackTask(eyes, living);
		});
	}

	private JsonObject moveItem(JsonObject args) {
		JsonObject refusal = cannotAct();
		if (refusal != null) {
			return refusal;
		}
		Integer count = args.has("count") ? args.get("count").getAsInt() : null;
		Integer to = args.has("to") ? args.get("to").getAsInt() : null;
		String problem = Items.move(client, args.get("from").getAsInt(), to, flag(args, "drop"), count);
		return problem != null ? error(problem) : client.screen == null ? pack.inventory() : menus.read();
	}

	private JsonObject respawn() {
		if (pilot.userInControl()) {
			return notInControl();
		}
		if (!client.player.isDeadOrDying()) {
			return error("You are not dead.");
		}
		client.player.respawn();
		return pilot.status();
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

	private CompletableFuture<JsonObject> click(JsonObject args) {
		JsonObject refusal = cannotAct();
		return refusal != null ? done(refusal)
				: menus.click(args.get("x").getAsInt(), args.get("y").getAsInt(), flag(args, "right"));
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

	private static List<BlockPos> positions(JsonArray array) {
		List<BlockPos> positions = new ArrayList<>();
		for (JsonElement element : array) {
			JsonArray xyz = element.getAsJsonArray();
			positions.add(new BlockPos(xyz.get(0).getAsBigDecimal().intValueExact(), xyz.get(1).getAsBigDecimal().intValueExact(),
					xyz.get(2).getAsBigDecimal().intValueExact()));
		}
		return positions;
	}

	/** An item id, with the usual namespace if none is given. */
	private static String id(JsonObject args, String name) {
		String item = text(args, name);
		return item.contains(":") ? item : "minecraft:" + item;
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
