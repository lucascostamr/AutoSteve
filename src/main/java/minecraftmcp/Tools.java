package minecraftmcp;

import com.google.gson.JsonObject;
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
			default -> done(error("Unknown tool."));
		};
	}

	private CompletableFuture<JsonObject> goTo(JsonObject args) {
		if (pilot.userInControl()) {
			return done(notInControl());
		}
		if (client.player.isDeadOrDying()) {
			return done(error("You are dead. Ask the user to respawn."));
		}
		BlockPos target = new BlockPos(coordinate(args, "x"), coordinate(args, "y"), coordinate(args, "z"));
		return pilot.goTo(target, args.has("allow_digging") && args.get("allow_digging").getAsBoolean());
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
