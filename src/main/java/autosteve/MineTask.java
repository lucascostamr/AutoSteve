package autosteve;

import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalGetToBlock;
import baritone.api.utils.input.Input;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Breaks the given blocks one after another, then walks over what they dropped. */
final class MineTask extends Task {
	private static final int TICKS_TO_REACH = 20 * 30;
	private static final int TICKS_TO_BREAK = 20 * 30;
	private static final int TICKS_TO_COLLECT = 20 * 8;
	private static final int TICKS_FOR_DROPS_TO_LAND = 15;

	private final List<BlockPos> blocks;
	private final boolean digging;
	private final Deque<BlockPos> left;
	private final List<BlockPos> mined = new ArrayList<>();
	private final List<String> skipped = new ArrayList<>();
	/** Ticks spent on the current block, or on collecting once no block is left. */
	private int ticks;
	private boolean breaking;

	MineTask(List<BlockPos> blocks, boolean digging) {
		this.blocks = blocks;
		this.digging = digging;
		this.left = new ArrayDeque<>(blocks);
	}

	static String key(List<BlockPos> blocks, boolean digging) {
		return "mine " + blocks + " " + digging;
	}

	@Override
	String key() {
		return key(blocks, digging);
	}

	@Override
	boolean digging() {
		return digging;
	}

	@Override
	JsonObject describe() {
		JsonObject action = new JsonObject();
		JsonObject mine = new JsonObject();
		mine.addProperty("blocks_left", left.size());
		action.add("mine", mine);
		return action;
	}

	@Override
	void start() {
	}

	@Override
	void report(JsonObject reply) {
		reply.addProperty("mined", mined.size());
		JsonArray problems = new JsonArray();
		skipped.forEach(problems::add);
		reply.add("skipped", problems);
	}

	@Override
	void cleanUp() {
		release();
	}

	@Override
	String tick() {
		ticks++;
		BlockPos pos = left.peek();
		if (pos == null) {
			return collect();
		}
		BlockState state = client.level.getBlockState(pos);
		if (breaking && state.isAir()) {
			mined.add(pos);
			next();
			return null;
		}
		BlockHitResult hit = reach(pos);
		if (hit == null) {
			approach(pos);
			return null;
		}
		if (walking()) {
			stopWalking();
		}
		if (!breaking && !holdBestTool(state)) {
			skip(pos, "you carry no tool that would make it drop");
			return null;
		}
		if (!breaking) {
			breaking = true;
			ticks = 0;
		}
		lookAt(hit.getLocation());
		baritone().getInputOverrideHandler().setInputForceState(Input.CLICK_LEFT, true);
		if (ticks > TICKS_TO_BREAK) {
			skip(pos, "takes too long to break");
		}
		return null;
	}

	/** Walks towards a block that cannot be touched from here. */
	private void approach(BlockPos pos) {
		if (breaking) {
			release();
			breaking = false;
			ticks = 0;
		}
		if (ticks == 1) {
			walkTo(new GoalGetToBlock(pos));
		} else if (ticks > TICKS_TO_REACH || ticks > 10 && !walking()) {
			// The same words whatever is there now: anything more would reveal what cannot be seen.
			skip(pos, "no clear view of it from anywhere reachable");
		}
	}

	private String collect() {
		if (ticks < TICKS_FOR_DROPS_TO_LAND) {
			return null;
		}
		ItemEntity drop = null;
		for (var entity : client.level.entitiesForRendering()) {
			if (entity instanceof ItemEntity item
					&& Eyes.clearLine(client.level, client.player.getEyePosition(), item.getBoundingBox().getCenter())
					&& mined.stream().anyMatch(pos -> item.position().closerThan(Vec3.atCenterOf(pos), 3))
					&& (drop == null || item.distanceTo(client.player) < drop.distanceTo(client.player))) {
				drop = item;
			}
		}
		if (drop == null || ticks > TICKS_TO_COLLECT) {
			return "done";
		}
		if (!walking()) {
			walkTo(new GoalBlock(drop.blockPosition()));
		}
		return null;
	}

	/** Takes the best carried tool in hand, from the backpack if need be. */
	private boolean holdBestTool(BlockState state) {
		var inventory = client.player.getInventory();
		// The backpack is out of reach while another menu is open.
		int slots = client.player.containerMenu == client.player.inventoryMenu ? 36 : 9;
		int best = java.util.stream.IntStream.range(0, slots).boxed()
				.max(Comparator.<Integer, Boolean>comparing(slot -> drops(inventory.getItem(slot), state))
						.thenComparing(slot -> inventory.getItem(slot).getDestroySpeed(state))
						.thenComparing(slot -> slot == inventory.getSelectedSlot())
						.thenComparing(slot -> slot < 9))
				.orElseThrow();
		if (!drops(inventory.getItem(best), state)) {
			return false;
		}
		if (best < 9) {
			inventory.setSelectedSlot(best);
		} else {
			client.gameMode.handleContainerInput(client.player.inventoryMenu.containerId, best, inventory.getSelectedSlot(),
					ContainerInput.SWAP, client.player);
		}
		return true;
	}

	private static boolean drops(ItemStack stack, BlockState state) {
		return !state.requiresCorrectToolForDrops() || stack.isCorrectToolForDrops(state);
	}

	private void skip(BlockPos pos, String reason) {
		skipped.add("[" + pos.toShortString() + "]: " + reason);
		next();
	}

	private void next() {
		release();
		stopWalking();
		left.remove();
		breaking = false;
		ticks = 0;
	}

	private void release() {
		baritone().getInputOverrideHandler().clearAllKeys();
	}
}
