package minecraftmcp;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.pathing.goals.Goal;
import com.google.gson.JsonObject;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.ClipContext;

/** Something the player keeps doing for several ticks. Pilot runs one at a time. Client thread only. */
abstract class Task {
	final Minecraft client = Minecraft.getInstance();
	/** Completed when the task ends or the caller has waited long enough. */
	CompletableFuture<JsonObject> reply;
	long waitingSince;
	float health;

	/** Two calls with the same key ask for the same thing, so the second one continues it. */
	abstract String key();

	/** Whether the path may break and place blocks. */
	abstract boolean digging();

	/** For status. */
	abstract JsonObject describe();

	abstract void start();

	/** @return how it ended, or null while it goes on */
	abstract String tick();

	/** Adds how far it got to the reply. */
	void report(JsonObject reply) {
	}

	void cleanUp() {
	}

	/** Called for a moment after the task ends, for what the server had not answered yet. @return true when nothing is left */
	boolean tidyUp() {
		return true;
	}

	static IBaritone baritone() {
		return BaritoneAPI.getProvider().getPrimaryBaritone();
	}

	void walkTo(Goal goal) {
		baritone().getCustomGoalProcess().setGoalAndPath(goal);
	}

	boolean walking() {
		return baritone().getCustomGoalProcess().isActive();
	}

	void stopWalking() {
		baritone().getPathingBehavior().cancelEverything();
	}

	/** Where on the block the eyes can rest with nothing in between and close enough to touch it, or null. */
	BlockHitResult reach(BlockPos pos) {
		Vec3 eyes = client.player.getEyePosition();
		Vec3 center = Vec3.atCenterOf(pos);
		double[][] offsets = {{0, 0, 0}, {0, 0.45, 0}, {0, -0.45, 0}, {0.45, 0, 0}, {-0.45, 0, 0}, {0, 0, 0.45}, {0, 0, -0.45}};
		for (double[] offset : offsets) {
			Vec3 way = center.add(offset[0], offset[1], offset[2]).subtract(eyes);
			Vec3 end = eyes.add(way.normalize().scale(client.player.blockInteractionRange() - 0.1));
			BlockHitResult hit = client.level.clip(new ClipContext(eyes, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, client.player));
			if (hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(pos)) {
				return hit;
			}
		}
		return null;
	}

	void lookAt(Vec3 point) {
		Vec3 way = point.subtract(client.player.getEyePosition());
		client.player.setYRot((float) Math.toDegrees(Math.atan2(-way.x, way.z)));
		client.player.setXRot((float) -Math.toDegrees(Math.atan2(way.y, Math.hypot(way.x, way.z))));
	}
}
