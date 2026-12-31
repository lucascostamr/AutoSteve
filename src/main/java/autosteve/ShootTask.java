package autosteve;

import autosteve.mixin.MinecraftAccessor;
import com.google.gson.JsonObject;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Shoots a seen creature with a bow, from where the player stands, until it dies. */
final class ShootTask extends Task {
	private static final float LOW_HEALTH = 6;
	private static final int TICKS_UNSEEN = 20 * 3;
	private static final int TICKS_TO_FIGHT = 20 * 60;
	/** A bow is fully drawn after 20 ticks. */
	private static final int TICKS_TO_DRAW = 22;
	private static final double ARROW_SPEED = 3;
	/** An arrow has landed well before this many ticks. */
	private static final int TICKS_OF_FLIGHT = 100;

	/** The task that has the bow drawn, so that only it can let the arrow go. */
	private static ShootTask drawing;
	/** Where the bow was, and where the hand went to stop drawing it. */
	private int bowSlot = -1;
	private int awaySlot;
	private int tidyTicks;

	private final Eyes eyes;
	private final LivingEntity target;
	private Vec3 lastPosition;
	private int ticks;
	private int unseen;
	private int arrows;

	ShootTask(Eyes eyes, LivingEntity target) {
		this.eyes = eyes;
		this.target = target;
	}

	static String key(int entity) {
		return "shoot " + entity;
	}

	@Override
	String key() {
		return key(target.getId());
	}

	@Override
	boolean digging() {
		return false;
	}

	@Override
	boolean stopsOnDamage() {
		return false;
	}

	@Override
	JsonObject describe() {
		JsonObject action = new JsonObject();
		action.addProperty("shoot", target.getId());
		return action;
	}

	@Override
	void start() {
		lastPosition = target.position();
	}

	@Override
	void report(JsonObject reply) {
		reply.addProperty("killed", target.isDeadOrDying() && eyes.sees(target));
		reply.addProperty("arrows_shot", arrows);
	}

	@Override
	void cleanUp() {
		putAway();
	}

	/** Takes the bow back in hand once the game has heard that it was put away. */
	@Override
	boolean tidyUp() {
		if (bowSlot < 0) {
			return true;
		}
		if (++tidyTicks < 3) {
			return false;
		}
		var inventory = client.player.getInventory();
		if (inventory.getSelectedSlot() == awaySlot) {
			inventory.setSelectedSlot(bowSlot);
		}
		bowSlot = -1;
		return true;
	}

	/** Stops drawing without shooting: letting go would shoot, holding something else does not. */
	private void putAway() {
		if (drawing != this) {
			return;
		}
		drawing = null;
		hold(client.options.keyUse, false);
		if (client.player != null && client.player.isUsingItem()) {
			var inventory = client.player.getInventory();
			bowSlot = inventory.getSelectedSlot();
			awaySlot = (bowSlot + 1) % 9;
			tidyTicks = 0;
			inventory.setSelectedSlot(awaySlot);
			client.player.stopUsingItem();
		}
	}

	static void forget() {
		drawing = null;
	}

	/** @return whether a drawn bow was put away, so it must not be let go of */
	static boolean stopFiring() {
		if (drawing == null) {
			return false;
		}
		drawing.putAway();
		return true;
	}

	@Override
	String tick() {
		// Holding the key keeps the bow drawn. Without this it would also click what is under the crosshair.
		((MinecraftAccessor) client).setRightClickDelay(4);
		if (target.isDeadOrDying()) {
			return eyes.sees(target) ? "done" : "lost sight of it";
		}
		if (client.gui.screen() != null) {
			return "a menu is open, close it first";
		}
		if (client.player.getHealth() <= LOW_HEALTH) {
			return "health is low";
		}
		if (++ticks > TICKS_TO_FIGHT) {
			return "gave up after a minute";
		}
		if (target.isRemoved() || !eyes.sees(target)) {
			putAway();
			return ++unseen > TICKS_UNSEEN ? "lost sight of it" : null;
		}
		unseen = 0;
		if (bowSlot >= 0 && !tidyUp()) {
			return null;
		}
		if (!holdItem("minecraft:bow")) {
			return "you are not carrying a bow";
		}
		if (client.player.getProjectile(client.player.getMainHandItem()).isEmpty()) {
			return "you have no arrows";
		}
		Vec3 movement = target.position().subtract(lastPosition);
		lastPosition = target.position();
		String problem = aim(movement);
		if (problem != null) {
			putAway();
			return problem;
		}
		if (!client.player.isUsingItem()) {
			client.gameMode.useItem(client.player, InteractionHand.MAIN_HAND);
			hold(client.options.keyUse, client.player.isUsingItem());
			drawing = client.player.isUsingItem() ? this : null;
		} else if (client.player.getTicksUsingItem() >= TICKS_TO_DRAW) {
			// The arrow flies where the game was last told the player looks, and the mouse may have moved since.
			client.getConnection().send(new ServerboundMovePlayerPacket.Rot(client.player.getYRot(), client.player.getXRot(),
					client.player.onGround(), client.player.horizontalCollision));
			drawing = null;
			client.gameMode.releaseUsingItem(client.player);
			hold(client.options.keyUse, false);
			arrows++;
		}
		return null;
	}

	/**
	 * Turns so that the arrow's arc ends on the target.
	 *
	 * @param movement how far the target moved in the last tick
	 * @return why it must not shoot, or null
	 */
	private String aim(Vec3 movement) {
		Vec3 from = client.player.getEyePosition().add(0, -0.1, 0);
		Vec3 center = target.getBoundingBox().getCenter();
		int flight = (int) Math.round(center.distanceTo(from) / ARROW_SPEED);
		Vec3 way = center.add(movement.x * flight, 0, movement.z * flight).subtract(from);
		double distance = Math.hypot(way.x, way.z);
		double low = -Math.PI / 2 + 0.01;
		double high = Math.PI / 4;
		for (int step = 0; step < 30; step++) {
			double middle = (low + high) / 2;
			if (heightAt(middle, distance) < way.y) {
				low = middle;
			} else {
				high = middle;
			}
		}
		if (Math.abs(heightAt(low, distance) - way.y) > 0.5) {
			return "it is out of range";
		}
		client.player.setYRot((float) Math.toDegrees(Math.atan2(-way.x, way.z)));
		client.player.setXRot((float) -Math.toDegrees(low));
		return clearFlight(from, new Vec3(way.x / distance, 0, way.z / distance), low, distance);
	}

	/** How high an arrow is after flying this far sideways. */
	private static double heightAt(double angle, double distance) {
		double across = 0;
		double up = 0;
		double speedAcross = Math.cos(angle) * ARROW_SPEED;
		double speedUp = Math.sin(angle) * ARROW_SPEED;
		for (int tick = 0; tick < 100; tick++) {
			if (across + speedAcross >= distance) {
				return up + speedUp * (distance - across) / speedAcross;
			}
			across += speedAcross;
			up += speedUp;
			speedAcross *= 0.99;
			speedUp = speedUp * 0.99 - 0.05;
		}
		return -Double.MAX_VALUE;
	}

	/** Follows the arc until it lands: no block before the target, and nobody who must not be hit anywhere on it. */
	private String clearFlight(Vec3 from, Vec3 across, double angle, double distance) {
		var bystanders = client.level.getEntitiesOfClass(LivingEntity.class,
				client.player.getBoundingBox().inflate(TICKS_OF_FLIGHT * ARROW_SPEED),
				other -> other != target && other != client.player && !Defense.hostile(other));
		Vec3 point = from;
		Vec3 speed = across.scale(Math.cos(angle) * ARROW_SPEED).add(0, Math.sin(angle) * ARROW_SPEED, 0);
		for (int tick = 0; tick < TICKS_OF_FLIGHT; tick++) {
			Vec3 next = point.add(speed);
			for (LivingEntity other : bystanders) {
				// Where it is, and where it is walking to by the time the arrow gets there. The margin is for scatter.
				var box = other.getBoundingBox()
						.expandTowards((other.getX() - other.xo) * tick, 0, (other.getZ() - other.zo) * tick)
						.inflate(1);
				if (box.clip(point, next).isPresent()) {
					return "someone else could be hit";
				}
			}
			var hit = client.level.clip(new ClipContext(point, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, client.player));
			if (hit.getType() != HitResult.Type.MISS) {
				return hit.getLocation().subtract(from).horizontalDistance() < distance - 0.7 ? "no clear shot, a block is in the way" : null;
			}
			point = next;
			speed = speed.scale(0.99).add(0, -0.05, 0);
		}
		return null;
	}
}
