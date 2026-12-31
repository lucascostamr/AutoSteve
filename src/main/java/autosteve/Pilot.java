package autosteve;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.Settings;
import baritone.api.utils.input.Input;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraft.network.chat.Component;

/** Acts for the model, one task at a time, while the user allows it. Client thread only. */
final class Pilot {
	/** Below 60 seconds, the usual request timeout of MCP clients. */
	private static final long MAX_WAIT_NANOS = Duration.ofSeconds(Integer.getInteger("autosteve.maxWaitSeconds", 50)).toNanos();

	private final Minecraft client;
	/** Null while the player stands still or moves by hand. */
	private Task task;
	/** A task that failed while nobody was waiting, and how. Reported when the model asks for it again. */
	private Task unreported;
	private String unreportedResult;
	/** The task that just ended, while it may still have something to put away. */
	private Task finished;
	private int tidyTicks;
	private boolean userInControl = true;
	private boolean userAllowsBreaking;
	private boolean userAllowsPlacing;
	private boolean userFreeLook;
	private final Defense defense;
	/** Below this many ticks of air, out of 300, getting a breath comes before anything else. */
	private static final int LOW_AIR = 120;
	private boolean surfacing;
	/** From where the player last breathed to where it is now. */
	private final Deque<Vec3> trail = new ArrayDeque<>();
	private Level trailLevel;

	Pilot(Minecraft client, Defense defense) {
		this.client = client;
		this.defense = defense;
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
		status.addProperty("armor", player.getArmorValue());
		status.addProperty("holding", BuiltInRegistries.ITEM.getKey(player.getMainHandItem().getItem()).toString());
		status.addProperty("time_of_day", player.level().getDayTime() % 24000);
		status.addProperty("dimension", player.level().dimension().location().toString());
		status.addProperty("control", userInControl ? "user" : "model");
		status.addProperty("air", Math.max(0, player.getAirSupply() * 100 / player.getMaxAirSupply()));
		status.add("threats", defense.threats());
		status.add("action", task == null ? JsonNull.INSTANCE : task.describe());
		return status;
	}

	/** Asking for what is already under way continues it instead of starting over. */
	CompletableFuture<JsonObject> run(Task next) {
		CompletableFuture<JsonObject> same = resume(next.key());
		if (same != null) {
			return same;
		}
		unreported = null;
		end("replaced");
		start(next);
		return await();
	}

	/** The answer for a task that was already asked for, or null if this one is new. */
	CompletableFuture<JsonObject> resume(String key) {
		if (unreported != null && unreported.key().equals(key)) {
			Task ended = unreported;
			unreported = null;
			return CompletableFuture.completedFuture(result(ended, unreportedResult));
		}
		if (task == null || !task.key().equals(key)) {
			return null;
		}
		task.reply.complete(result(task, "still working")); // only the latest caller waits
		return await();
	}

	private CompletableFuture<JsonObject> await() {
		task.reply = new CompletableFuture<>();
		task.waitingSince = System.nanoTime();
		return task.reply;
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
			client.player.displayClientMessage(Component.translatable("autosteve.control.model"), true);
			return;
		}
		takeOver();
	}

	void tick() {
		if (client.player == null) {
			leaveWorld();
			return;
		}
		if (finished != null && (finished.tidyUp() || ++tidyTicks > 40)) {
			finished = null;
		}
		if (!userInControl && movesByHand()) {
			takeOver();
			return;
		}
		leaveTrail();
		if (!userInControl && !(task instanceof AttackTask)) {
			// While swimming out, turning towards a mob would steer the player the wrong way.
			defense.tick(task == null && !(surfacing && client.player.isUnderWater()));
		}
		if (!userInControl && breathe()) {
			return;
		}
		if (task == null) {
			return;
		}
		if (client.player.getHealth() < task.health && task.stopsOnDamage()) {
			end("took damage");
			return;
		}
		task.health = client.player.getHealth();
		if (finished != null) {
			return; // let the last task put its things away first
		}
		String outcome = task.tick();
		if (outcome != null) {
			end(outcome);
			return;
		}
		if (System.nanoTime() - task.waitingSince > MAX_WAIT_NANOS) {
			task.reply.complete(result(task, "still working"));
		}
	}

	/** Gets the head out of the water before it is too late. @return true while that is all the player does */
	private boolean breathe() {
		LocalPlayer player = client.player;
		if (!surfacing) {
			if (!player.isUnderWater() || player.getAirSupply() >= LOW_AIR) {
				return false;
			}
			end("running out of air");
			surfacing = true;
		}
		// Not merely out of the water for a moment: a jump clears the surface and falls back in.
		if (!player.isInWater() && player.onGround()) {
			stopSurfacing();
			return false;
		}
		var keys = baritone().getInputOverrideHandler();
		keys.clearAllKeys();
		if (openAbove() || trail.isEmpty()) {
			// Held until the next task, which also keeps the player afloat afterwards.
			keys.setInputForceState(Input.JUMP, true);
			return true;
		}
		// Something is in the way overhead: swim back the way the player came. Route planning does not work submerged.
		Vec3 next = trail.peekLast();
		if (trail.size() > 1 && player.position().distanceTo(next) < 1) {
			trail.removeLast();
			next = trail.peekLast();
		}
		Task.lookAt(new Vec3(next.x, player.getEyeY(), next.z));
		keys.setInputForceState(Input.MOVE_FORWARD, true);
		keys.setInputForceState(Input.JUMP, next.y > player.getY() + 0.3);
		keys.setInputForceState(Input.SNEAK, next.y < player.getY() - 0.3);
		return true;
	}

	private boolean openAbove() {
		var level = client.player.level();
		BlockPos pos = BlockPos.containing(client.player.getEyePosition());
		while (level.getFluidState(pos).is(FluidTags.WATER)) {
			pos = pos.above();
		}
		return level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
	}

	/** Remembers where the player has been since it last had its head out of the water, whoever was steering. */
	private void leaveTrail() {
		LocalPlayer player = client.player;
		if (trailLevel != player.level() || !player.isUnderWater() && !surfacing) {
			trailLevel = player.level();
			trail.clear();
		}
		if (!surfacing && (trail.isEmpty() || trail.peekLast().distanceTo(player.position()) >= 1) && trail.size() < 500) {
			trail.addLast(player.position());
		}
	}

	private void stopSurfacing() {
		if (surfacing) {
			surfacing = false;
			baritone().getInputOverrideHandler().clearAllKeys();
			baritone().getPathingBehavior().cancelEverything();
		}
	}

	private void start(Task next) {
		stopSurfacing();
		task = next;
		task.health = client.player.getHealth();
		Settings settings = BaritoneAPI.getSettings();
		userAllowsBreaking = settings.allowBreak.value;
		userAllowsPlacing = settings.allowPlace.value;
		settings.allowBreak.value = task.digging();
		settings.allowPlace.value = task.digging();
		// Free look moves the body without turning the view, which looks like walking backwards.
		userFreeLook = settings.freeLook.value;
		settings.freeLook.value = false;
		task.start();
	}

	private void end(String outcome) {
		if (task == null) {
			return;
		}
		Task ended = task;
		CompletableFuture<JsonObject> reply = release();
		boolean waiting = reply.complete(result(ended, outcome));
		if (!waiting && !outcome.equals("stopped") && !outcome.equals("replaced") && !outcome.equals("user took over")) {
			unreported = ended;
			unreportedResult = outcome;
		}
	}

	private void takeOver() {
		stopSurfacing();
		userInControl = true;
		end("user took over");
		baritone().getPathingBehavior().forceCancel(); // the user's keys must work at once, even mid-jump
		client.player.displayClientMessage(Component.translatable("autosteve.control.user"), true);
	}

	private void leaveWorld() {
		userInControl = true;
		unreported = null;
		if (task != null) {
			release().complete(Tools.error("The world was closed."));
		}
	}

	private CompletableFuture<JsonObject> release() {
		Task ended = task;
		task = null;
		if (client.player != null) {
			ended.cleanUp();
			if (finished == null) {
				finished = ended;
				tidyTicks = 0;
			}
		}
		ShootTask.forget(); // a disconnect mid-draw skips cleanUp
		baritone().getPathingBehavior().cancelEverything();
		BaritoneAPI.getSettings().allowBreak.value = userAllowsBreaking;
		BaritoneAPI.getSettings().allowPlace.value = userAllowsPlacing;
		BaritoneAPI.getSettings().freeLook.value = userFreeLook;
		return ended.reply;
	}

	/** Without sneak, which can be a toggle that stays on. */
	private boolean movesByHand() {
		Options keys = client.options;
		return Stream.of(keys.keyUp, keys.keyDown, keys.keyLeft, keys.keyRight, keys.keyJump)
				.anyMatch(KeyMapping::isDown);
	}

	private BlockPos feet() {
		return baritone().getPlayerContext().playerFeet();
	}

	private JsonObject result(String outcome) {
		// Only what may have changed or needs attention: every word here is paid for again on each action.
		JsonObject status = status();
		JsonObject reply = new JsonObject();
		reply.addProperty("result", outcome);
		for (String name : new String[] {"position", "health", "food"}) {
			reply.add(name, status.get(name));
		}
		if (userInControl) {
			reply.add("control", status.get("control"));
		}
		if (status.get("air").getAsInt() < 100) {
			reply.add("air", status.get("air"));
		}
		if (!status.getAsJsonArray("threats").isEmpty()) {
			reply.add("threats", status.get("threats"));
		}
		return reply;
	}

	private JsonObject result(Task finished, String outcome) {
		JsonObject reply = result(outcome);
		finished.report(reply);
		return reply;
	}

	private static IBaritone baritone() {
		return Task.baritone();
	}

	static JsonObject json(BlockPos pos) {
		JsonObject position = new JsonObject();
		position.addProperty("x", pos.getX());
		position.addProperty("y", pos.getY());
		position.addProperty("z", pos.getZ());
		return position;
	}
}
