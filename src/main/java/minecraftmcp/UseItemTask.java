package minecraftmcp;

import com.google.gson.JsonObject;
import minecraftmcp.mixin.MinecraftAccessor;
import net.minecraft.world.InteractionHand;

/** Uses an item by itself and holds on until it is finished: eating, drinking. */
final class UseItemTask extends Task {
	private static final int MAX_TICKS = 20 * 10;

	private final String item;
	private int ticks;

	UseItemTask(String item) {
		this.item = item;
	}

	static String key(String item) {
		return "use_item " + item;
	}

	@Override
	String key() {
		return key(item);
	}

	@Override
	boolean digging() {
		return false;
	}

	@Override
	JsonObject describe() {
		JsonObject action = new JsonObject();
		action.addProperty("use_item", item);
		return action;
	}

	@Override
	void start() {
	}

	@Override
	void cleanUp() {
		hold(client.options.keyUse, false);
		if (client.player.isUsingItem()) {
			client.gameMode.releaseUsingItem(client.player);
		}
	}

	@Override
	String tick() {
		// The key is held only to keep eating. Without this it would also click whatever is under the crosshair.
		((MinecraftAccessor) client).setRightClickDelay(4);
		if (ticks++ == 0) {
			if (client.gui.screen() != null) {
				return "a menu is open, close it first";
			}
			if (!holdItem(item)) {
				return "you are not carrying " + item;
			}
			// Towards the sky, so that the click does not land on a chest or a creature instead.
			client.player.setXRot(-90);
			if (!client.gameMode.useItem(client.player, InteractionHand.MAIN_HAND).consumesAction()) {
				return "the game did not allow it";
			}
			hold(client.options.keyUse, client.player.isUsingItem());
			return null;
		}
		if (client.player.isUsingItem()) {
			return ticks > MAX_TICKS ? "stopped after holding it for a while" : null;
		}
		return "done";
	}
}
