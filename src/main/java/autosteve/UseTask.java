package autosteve;

import baritone.api.pathing.goals.GoalGetToBlock;
import baritone.api.pathing.goals.GoalNear;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

/** Right-clicks a seen block or creature, optionally with a given item in hand. */
final class UseTask extends Task {
	private static final int TICKS_TO_ANSWER = 10;

	/** Exactly one of the two is null. */
	private final BlockPos block;
	private final Entity entity;
	/** Null to use whatever is in the hand. */
	private final String item;
	private int clicked;

	private final Eyes eyes;

	UseTask(Eyes eyes, BlockPos block, Entity entity, String item) {
		this.eyes = eyes;
		this.block = block;
		this.entity = entity;
		this.item = item;
	}

	static String key(BlockPos block, int entity, String item) {
		return "use " + (block != null ? block.toShortString() : "entity " + entity) + " " + item;
	}

	@Override
	String key() {
		return key(block, entity == null ? -1 : entity.getId(), item);
	}

	@Override
	boolean digging() {
		return false;
	}

	@Override
	JsonObject describe() {
		JsonObject action = new JsonObject();
		action.addProperty("use", block != null ? block.toShortString() : "a creature");
		return action;
	}

	@Override
	void start() {
	}

	@Override
	void report(JsonObject reply) {
		reply.addProperty("menu_open", client.screen != null);
	}

	@Override
	String tick() {
		if (clicked > 0) {
			return ++clicked < TICKS_TO_ANSWER ? null : "done";
		}
		if (client.screen != null) {
			return "a menu is open, close it first";
		}
		if (item != null && !holdItem(item)) {
			return "you are not carrying " + item;
		}
		return block != null ? useBlock() : useEntity();
	}

	private String useBlock() {
		BlockHitResult hit = reach(block);
		if (hit == null) {
			String problem = walkTowards(new GoalGetToBlock(block));
			return problem == null ? null : "no clear view of it from anywhere reachable";
		}
		stopWalking();
		lookAt(hit.getLocation());
		// Buckets and the like do nothing to the block itself and act through the second call, as a real click does.
		if (!client.gameMode.useItemOn(client.player, InteractionHand.MAIN_HAND, hit).consumesAction()) {
			client.gameMode.useItem(client.player, InteractionHand.MAIN_HAND);
		}
		clicked = 1;
		return null;
	}

	private String useEntity() {
		if (!entity.isAlive() || !eyes.sees(entity)) {
			return "lost sight of it";
		}
		Vec3 point = aimAt(entity);
		if (point == null) {
			String problem = walkTowards(new GoalNear(entity.blockPosition(), 1));
			return problem == null ? null : "cannot reach it";
		}
		stopWalking();
		lookAt(point);
		// The same two steps as a right click: the exact spot first, for armour stands and the like, then the creature.
		if (!client.gameMode.interactAt(client.player, entity, new EntityHitResult(entity, point), InteractionHand.MAIN_HAND)
				.consumesAction()) {
			client.gameMode.interact(client.player, entity, InteractionHand.MAIN_HAND);
		}
		clicked = 1;
		return null;
	}
}
