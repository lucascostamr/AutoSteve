package minecraftmcp;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.Settings;
import baritone.api.pathing.goals.GoalBlock;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/** Moves the player for the model, one walk at a time. Client thread only. */
final class Pilot {
	/** Below 60 seconds, the usual request timeout of MCP clients. */
	private static final long MAX_WAIT_NANOS = Duration.ofSeconds(Integer.getInteger("minecraftmcp.maxWaitSeconds", 50)).toNanos();

	private static final class Walk {
		final BlockPos target;
		final boolean digging;
		/** Completed when the walk ends or the caller has waited long enough. */
		CompletableFuture<JsonObject> reply;
		long waitingSince;
		float health;

		Walk(BlockPos target, boolean digging) {
			this.target = target;
			this.digging = digging;
		}

		boolean leadsTo(BlockPos target, boolean digging) {
			return this.target.equals(target) && this.digging == digging;
		}
	}

	private final Minecraft client;
	/** Null while the player stands still or moves by hand. */
	private Walk walk;
	/** A walk that failed while nobody was waiting, and how. Reported when the model asks for that walk again. */
	private Walk unreported;
	private String unreportedResult;
	private boolean userInControl = true;
	private boolean userAllowsBreaking;
	private boolean userAllowsPlacing;

	Pilot(Minecraft client) {
		this.client = client;
	}

	boolean userInControl() {
		return userInControl;
	}

	JsonObject status() {
		LocalPlayer player = client.player;
		JsonObject status = new JsonObject();
		status.add("position", json(feet()));
		status.addProperty("health", Math.ceil(player.getHealth()));
		status.addProperty("food", player.getFoodData().getFoodLevel());
		status.addProperty("dimension", player.level().dimension().identifier().toString());
		status.addProperty("control", userInControl ? "user" : "model");
		status.add("action", walk == null ? JsonNull.INSTANCE : action());
		return status;
	}

	/** Asking for the walk already under way continues it instead of starting over. */
	CompletableFuture<JsonObject> goTo(BlockPos target, boolean digging) {
		Walk ended = unreported;
		unreported = null;
		if (ended != null && ended.leadsTo(target, digging)) {
			return CompletableFuture.completedFuture(result(unreportedResult));
		}
		if (walk != null && walk.leadsTo(target, digging)) {
			walk.reply.complete(result("still walking")); // only the latest caller waits
		} else {
			end("replaced");
			start(new Walk(target, digging));
		}
		walk.reply = new CompletableFuture<>();
		walk.waitingSince = System.nanoTime();
		return walk.reply;
	}

	JsonObject stop() {
		end("stopped");
		unreported = null;
		return result("stopped");
	}

	void toggleControl() {
		if (userInControl) {
			userInControl = false;
			unreported = null;
			client.player.sendOverlayMessage(Component.translatable("minecraft-mcp.control.model"));
			return;
		}
		takeOver();
	}

	void tick() {
		if (client.player == null) {
			leaveWorld();
			return;
		}
		if (!userInControl && movesByHand()) {
			takeOver();
			return;
		}
		if (walk == null) {
			return;
		}
		if (client.player.getHealth() < walk.health) {
			end("took damage");
			return;
		}
		walk.health = client.player.getHealth();
		boolean walking = baritone().getCustomGoalProcess().isActive();
		if (walk.target.equals(feet()) && (client.player.onGround() || !walking)) {
			end("arrived");
			return;
		}
		if (!walking) {
			end("no route found");
			return;
		}
		if (System.nanoTime() - walk.waitingSince > MAX_WAIT_NANOS) {
			walk.reply.complete(result("still walking"));
		}
	}

	private void start(Walk next) {
		walk = next;
		walk.health = client.player.getHealth();
		Settings settings = BaritoneAPI.getSettings();
		userAllowsBreaking = settings.allowBreak.value;
		userAllowsPlacing = settings.allowPlace.value;
		settings.allowBreak.value = walk.digging;
		settings.allowPlace.value = walk.digging;
		baritone().getCustomGoalProcess().setGoalAndPath(new GoalBlock(walk.target));
	}

	private void end(String result) {
		if (walk == null) {
			return;
		}
		Walk ended = walk;
		boolean waiting = release().complete(result(result));
		if (!waiting && (result.equals("took damage") || result.equals("no route found"))) {
			unreported = ended;
			unreportedResult = result;
		}
	}

	private void takeOver() {
		userInControl = true;
		end("user took over");
		baritone().getPathingBehavior().forceCancel(); // the user's keys must work at once, even mid-jump
		client.player.sendOverlayMessage(Component.translatable("minecraft-mcp.control.user"));
	}

	private void leaveWorld() {
		userInControl = true;
		unreported = null;
		if (walk != null) {
			release().complete(Tools.error("The world was closed."));
		}
	}

	private CompletableFuture<JsonObject> release() {
		CompletableFuture<JsonObject> reply = walk.reply;
		walk = null;
		baritone().getPathingBehavior().cancelEverything();
		BaritoneAPI.getSettings().allowBreak.value = userAllowsBreaking;
		BaritoneAPI.getSettings().allowPlace.value = userAllowsPlacing;
		return reply;
	}

	/** Without sneak, which can be a toggle that stays on. */
	private boolean movesByHand() {
		Options keys = client.options;
		return Stream.of(keys.keyUp, keys.keyDown, keys.keyLeft, keys.keyRight, keys.keyJump)
				.anyMatch(KeyMapping::isDown);
	}

	private JsonObject action() {
		JsonObject action = new JsonObject();
		action.add("go_to", json(walk.target));
		return action;
	}

	private BlockPos feet() {
		return baritone().getPlayerContext().playerFeet();
	}

	private JsonObject result(String result) {
		JsonObject reply = new JsonObject();
		reply.addProperty("result", result);
		status().asMap().forEach(reply::add);
		return reply;
	}

	private static IBaritone baritone() {
		return BaritoneAPI.getProvider().getPrimaryBaritone();
	}

	private static JsonObject json(BlockPos pos) {
		JsonObject position = new JsonObject();
		position.addProperty("x", pos.getX());
		position.addProperty("y", pos.getY());
		position.addProperty("z", pos.getZ());
		return position;
	}
}
