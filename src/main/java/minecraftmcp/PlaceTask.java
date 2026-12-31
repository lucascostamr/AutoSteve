package minecraftmcp;

import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalComposite;
import baritone.api.pathing.goals.GoalNear;
import baritone.api.utils.input.Input;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;

/** Puts a block in each of the given spaces, against a neighbour the model has seen. */
final class PlaceTask extends Task {
	/** The server has to learn that the player sneaks before the click, or chests and the like would open. */
	private static final int TICKS_TO_SNEAK = 3;
	private static final int TICKS_TO_ANSWER = 8;

	private final Eyes eyes;
	private final String item;
	private final List<BlockPos> targets;
	private final boolean digging;
	private final Deque<BlockPos> left;
	private final List<String> skipped = new ArrayList<>();
	private int placed;
	private int sneaking;
	private int clicked;
	private BlockState before;

	PlaceTask(Eyes eyes, String item, List<BlockPos> targets, boolean digging) {
		this.eyes = eyes;
		this.item = item;
		this.targets = targets;
		this.digging = digging;
		this.left = new ArrayDeque<>(targets);
	}

	static String key(String item, List<BlockPos> targets, boolean digging) {
		return "place " + item + " " + targets + " " + digging;
	}

	@Override
	String key() {
		return key(item, targets, digging);
	}

	@Override
	boolean digging() {
		return digging;
	}

	@Override
	JsonObject describe() {
		JsonObject action = new JsonObject();
		action.addProperty("place", item);
		action.addProperty("blocks_left", left.size());
		return action;
	}

	@Override
	void start() {
	}

	@Override
	void report(JsonObject reply) {
		reply.addProperty("placed", placed);
		JsonArray problems = new JsonArray();
		skipped.forEach(problems::add);
		reply.add("skipped", problems);
	}

	@Override
	void cleanUp() {
		baritone().getInputOverrideHandler().clearAllKeys();
	}

	@Override
	String tick() {
		BlockPos target = left.peek();
		if (target == null) {
			return "done";
		}
		if (clicked > 0) {
			return confirm(target);
		}
		if (client.gui.screen() != null || client.player.containerMenu != client.player.inventoryMenu) {
			return "a menu is open, close it first";
		}
		if (client.player.getBoundingBox().intersects(new AABB(target))) {
			String problem = walkTowards(beside(target));
			return problem == null ? null : skip(target, "you are standing there");
		}
		List<Direction> seen = new ArrayList<>();
		for (Direction side : Direction.values()) {
			if (eyes.remembers(target.relative(side))) {
				seen.add(side);
			}
		}
		if (seen.isEmpty()) {
			return skip(target, "no block you have seen is next to it");
		}
		BlockHitResult hit = seen.stream().map(side -> reachFace(target.relative(side), side.getOpposite()))
				.filter(found -> found != null).findFirst().orElse(null);
		if (hit == null) {
			String problem = walkTowards(new GoalNear(target, 2));
			return problem == null ? null : skip(target, "cannot get a clear view of a side to place against");
		}
		stopWalking();
		if (!holdItem(item)) {
			return "you are not carrying " + item;
		}
		baritone().getInputOverrideHandler().setInputForceState(Input.SNEAK, true);
		lookAt(hit.getLocation());
		if (++sneaking < TICKS_TO_SNEAK) {
			return null;
		}
		before = client.level.getBlockState(target);
		client.gameMode.useItemOn(client.player, InteractionHand.MAIN_HAND, hit);
		clicked = 1;
		return null;
	}

	/** Any of the four columns next to the target, at the height the player stands at. */
	private Goal beside(BlockPos target) {
		BlockPos column = target.atY(client.player.blockPosition().getY());
		return new GoalComposite(Direction.Plane.HORIZONTAL.stream()
				.map(side -> new GoalBlock(column.relative(side))).toArray(Goal[]::new));
	}

	private String confirm(BlockPos target) {
		if (++clicked < TICKS_TO_ANSWER) {
			return null;
		}
		BlockState now = client.level.getBlockState(target);
		if (now.isAir() || now == before) {
			return skip(target, "the game did not allow it");
		}
		placed++;
		eyes.remember(target);
		return next();
	}

	private String skip(BlockPos target, String reason) {
		skipped.add("[" + target.toShortString() + "]: " + reason);
		return next();
	}

	private String next() {
		cleanUp();
		stopWalking();
		resetWalk();
		left.remove();
		sneaking = 0;
		clicked = 0;
		return null;
	}
}
