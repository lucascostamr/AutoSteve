package minecraftmcp;

import baritone.api.pathing.goals.GoalGetToBlock;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.AbstractCraftingMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.display.RecipeDisplayEntry;
import net.minecraft.world.phys.BlockHitResult;

/** Crafts through the recipe book, opening a crafting table first when the recipe needs one. */
final class CraftTask extends Task {
	/** Time for the server to answer a click. */
	private static final int TICKS_TO_ANSWER = 10;
	private static final int TICKS_TO_REACH = 20 * 30;

	private final String item;
	private final int count;
	private final RecipeDisplayEntry recipe;
	/** Null when the recipe fits the inventory grid. */
	private final BlockPos table;
	private int made;
	private int ticks;
	private int placedAt;
	private boolean openedTable;
	private boolean sawTable;

	CraftTask(String item, int count, RecipeDisplayEntry recipe, BlockPos table) {
		this.item = item;
		this.count = count;
		this.recipe = recipe;
		this.table = table;
	}

	static String key(String item, int count) {
		return "craft " + item + " " + count;
	}

	@Override
	String key() {
		return key(item, count);
	}

	@Override
	boolean digging() {
		return false;
	}

	@Override
	JsonObject describe() {
		JsonObject action = new JsonObject();
		action.addProperty("craft", item);
		return action;
	}

	@Override
	void start() {
		if (table != null && !(client.player.containerMenu instanceof CraftingMenu) && reach(table) == null) {
			walkTo(new GoalGetToBlock(table));
		}
	}

	@Override
	void report(JsonObject reply) {
		reply.addProperty("made", made);
	}

	@Override
	void cleanUp() {
		if (table == null && client.player.containerMenu == client.player.inventoryMenu) {
			// Has the server hand back whatever is left in the grid, without closing anything on the user's screen.
			// The server closes whichever menu is open, so only send this when that is the inventory.
			client.player.connection.send(new ServerboundContainerClosePacket(client.player.inventoryMenu.containerId));
		} else if (openedTable && client.player.containerMenu instanceof CraftingMenu) {
			// A table the user opened stays open.
			client.player.closeContainer();
		}
	}

	@Override
	boolean tidyUp() {
		if (!openedTable || sawTable) {
			return true;
		}
		if (!(client.player.containerMenu instanceof CraftingMenu)) {
			return false;
		}
		client.player.closeContainer();
		return true;
	}

	@Override
	String tick() {
		ticks++;
		if (table != null && !(client.player.containerMenu instanceof CraftingMenu)) {
			return sawTable ? "the crafting table was closed" : openTable();
		}
		sawTable = table != null;
		AbstractCraftingMenu menu = table == null ? client.player.inventoryMenu : (AbstractCraftingMenu) client.player.containerMenu;
		if (client.player.containerMenu != menu) {
			return "a menu is open, close it first";
		}
		if (placedAt == 0) {
			client.gameMode.handlePlaceRecipe(menu.containerId, recipe.id(), false);
			placedAt = ticks;
			return null;
		}
		if (ticks - placedAt < TICKS_TO_ANSWER) {
			return null;
		}
		ItemStack result = menu.getResultSlot().getItem();
		if (result.isEmpty()) {
			return made >= count ? "done" : "missing ingredients";
		}
		int before = client.player.getInventory().countItem(result.getItem());
		int size = result.getCount();
		client.gameMode.handleContainerInput(menu.containerId, menu.getResultSlot().index, 0, ContainerInput.QUICK_MOVE, client.player);
		if (client.player.getInventory().countItem(recipe.resultItems(net.minecraft.world.item.crafting.display.SlotDisplayContext
				.fromLevel(client.level)).getFirst().getItem()) <= before) {
			return "the inventory is full";
		}
		made += size;
		placedAt = 0;
		return made >= count ? "done" : null;
	}

	private String openTable() {
		if (openedTable) {
			return ticks > TICKS_TO_ANSWER ? "the crafting table did not open" : null;
		}
		BlockHitResult hit = reach(table);
		if (hit == null) {
			return ticks > TICKS_TO_REACH || ticks > 10 && !walking() ? "cannot reach the crafting table" : null;
		}
		stopWalking();
		if (!client.player.onGround()) {
			return null;
		}
		lookAt(hit.getLocation());
		client.gameMode.useItemOn(client.player, InteractionHand.MAIN_HAND, hit);
		openedTable = true;
		ticks = 0;
		return null;
	}
}
