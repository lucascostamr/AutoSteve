package minecraftmcp;

import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.pathing.goals.Goal;
import com.google.gson.JsonObject;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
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
	private int walkTicks;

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

	boolean stopsOnDamage() {
		return true;
	}

	/** Call once per tick until close enough. @return null while on the way, else why it will not get there */
	String walkTowards(Goal goal) {
		if (walkTicks++ == 0) {
			walkTo(goal);
			return null;
		}
		return walkTicks > 20 * 30 || walkTicks > 10 && !walking() ? "cannot get there" : null;
	}

	void resetWalk() {
		walkTicks = 0;
	}

	/** Puts a carried item in the hand. @return false if the player has none */
	boolean holdItem(String id) {
		var inventory = client.player.getInventory();
		if (is(inventory.getSelectedItem(), id)) {
			return true;
		}
		if (client.player.containerMenu != client.player.inventoryMenu) {
			return false; // the swap below would be ignored
		}
		for (int slot = 0; slot < 36; slot++) {
			if (!is(inventory.getItem(slot), id)) {
				continue;
			}
			if (slot < 9) {
				inventory.setSelectedSlot(slot);
			} else {
				client.gameMode.handleContainerInput(client.player.inventoryMenu.containerId, slot, inventory.getSelectedSlot(),
						ContainerInput.SWAP, client.player);
			}
			return true;
		}
		return false;
	}

	private static boolean is(ItemStack stack, String id) {
		return !stack.isEmpty() && BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(id);
	}

	/** Presses or lets go, also for keys set to "toggle", where only another press lets go. */
	static void hold(KeyMapping key, boolean down) {
		if (key.isDown() == down) {
			return;
		}
		key.setDown(down);
		if (key.isDown() != down) {
			key.setDown(true);
		}
	}

	/** A point of the creature that a click could land on: close enough, with no block or other creature in the way. */
	static Vec3 aimAt(Entity target) {
		Minecraft client = Minecraft.getInstance();
		Vec3 eyes = client.player.getEyePosition();
		AABB box = target.getBoundingBox();
		Vec3 nearest = new Vec3(Math.clamp(eyes.x, box.minX, box.maxX), Math.clamp(eyes.y, box.minY, box.maxY),
				Math.clamp(eyes.z, box.minZ, box.maxZ));
		for (Vec3 point : new Vec3[] {box.getCenter(), target.getEyePosition(), nearest}) {
			if (eyes.distanceTo(point) > client.player.entityInteractionRange() - 0.3) {
				continue;
			}
			// Glass can be seen through but not hit through.
			if (client.level.clip(new ClipContext(eyes, point, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, client.player))
					.getType() != HitResult.Type.MISS) {
				continue;
			}
			boolean covered = false;
			for (Entity other : client.level.entitiesForRendering()) {
				covered |= other != target && other != client.player && other.isPickable()
						&& other.getBoundingBox().clip(eyes, point).isPresent();
			}
			if (!covered) {
				return point;
			}
		}
		return null;
	}

	/** Like reach, but the line has to arrive on the given side of the block. */
	BlockHitResult reachFace(BlockPos pos, Direction side) {
		Vec3 eyes = client.player.getEyePosition();
		Vec3 face = Vec3.atCenterOf(pos).add(side.getStepX() * 0.5, side.getStepY() * 0.5, side.getStepZ() * 0.5);
		for (double a : new double[] {0, 0.3, -0.3}) {
			for (double b : new double[] {0, 0.3, -0.3}) {
				Vec3 point = face.add(side.getStepX() != 0 ? 0 : a, side.getStepY() != 0 ? 0 : side.getStepX() != 0 ? a : b,
						side.getStepZ() != 0 ? 0 : b);
				Vec3 end = eyes.add(point.subtract(eyes).normalize().scale(client.player.blockInteractionRange() - 0.1));
				BlockHitResult hit = client.level.clip(new ClipContext(eyes, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, client.player));
				if (hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(pos) && hit.getDirection() == side) {
					return hit;
				}
			}
		}
		return null;
	}

	/** Where on the block the eyes can rest with nothing in between and close enough to touch it, or null. */
	BlockHitResult reach(BlockPos pos) {
		Vec3 eyes = client.player.getEyePosition();
		Vec3 center = Vec3.atCenterOf(pos);
		// Water and lava have no outline; a bucket has to be able to aim at them.
		var fluids = client.level.getFluidState(pos).isSource() ? ClipContext.Fluid.SOURCE_ONLY : ClipContext.Fluid.NONE;
		double[][] offsets = {{0, 0, 0}, {0, 0.45, 0}, {0, -0.45, 0}, {0.45, 0, 0}, {-0.45, 0, 0}, {0, 0, 0.45}, {0, 0, -0.45}};
		for (double[] offset : offsets) {
			Vec3 way = center.add(offset[0], offset[1], offset[2]).subtract(eyes);
			Vec3 end = eyes.add(way.normalize().scale(client.player.blockInteractionRange() - 0.1));
			BlockHitResult hit = client.level.clip(new ClipContext(eyes, end, ClipContext.Block.OUTLINE, fluids, client.player));
			if (hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(pos)) {
				return hit;
			}
		}
		return null;
	}

	static void lookAt(Vec3 point) {
		Minecraft client = Minecraft.getInstance();
		Vec3 way = point.subtract(client.player.getEyePosition());
		client.player.setYRot((float) Math.toDegrees(Math.atan2(-way.x, way.z)));
		client.player.setXRot((float) -Math.toDegrees(Math.atan2(way.y, Math.hypot(way.x, way.z))));
	}
}
