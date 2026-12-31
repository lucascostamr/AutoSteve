package minecraftmcp;

import baritone.api.pathing.goals.GoalBlock;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;

final class WalkTask extends Task {
	private final BlockPos target;
	private final boolean digging;

	WalkTask(BlockPos target, boolean digging) {
		this.target = target;
		this.digging = digging;
	}

	@Override
	String key() {
		return "go_to " + target.toShortString() + " " + digging;
	}

	@Override
	boolean digging() {
		return digging;
	}

	@Override
	JsonObject describe() {
		JsonObject action = new JsonObject();
		action.add("go_to", Pilot.json(target));
		return action;
	}

	@Override
	void start() {
		walkTo(new GoalBlock(target));
	}

	@Override
	String tick() {
		boolean walking = walking();
		if (target.equals(baritone().getPlayerContext().playerFeet()) && (client.player.onGround() || !walking)) {
			return "arrived";
		}
		return walking ? null : "no route found";
	}
}
