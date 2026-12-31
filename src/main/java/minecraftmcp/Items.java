package minecraftmcp;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** Moves stacks around in the open menu, or in the inventory when none is open. */
final class Items {
	private Items() {
	}

	/**
	 * With a menu open, slots are its menu_slot numbers. Without one, they are the numbers the inventory tool gives.
	 *
	 * @param to null to shift-click, "drop" to throw out, or a slot number
	 * @param count null for the whole stack
	 * @return why nothing was moved, or null
	 */
	static String move(Minecraft client, int from, JsonElement to, Integer count) {
		AbstractContainerMenu menu = client.player.containerMenu;
		boolean inventory = menu == client.player.inventoryMenu;
		boolean drop = to != null && to.getAsString().equals("drop");
		int source = inventory ? inventorySlot(from) : from;
		int target = to == null || drop ? -1 : inventory ? inventorySlot(to.getAsInt()) : to.getAsInt();
		if (source < 0 || source >= menu.slots.size() || to != null && !drop && (target < 0 || target >= menu.slots.size())) {
			return "There is no such slot.";
		}
		if (!menu.getSlot(source).hasItem()) {
			return "That slot is empty.";
		}
		if (!menu.getCarried().isEmpty()) {
			return "The user is holding a stack with the cursor.";
		}
		if (!menu.getSlot(source).mayPickup(client.player)) {
			return "That stack cannot be taken off.";
		}
		if (target >= 0 && target != source) {
			String problem = cannotPut(menu.getSlot(source), menu.getSlot(target), count);
			if (problem != null) {
				return problem;
			}
		}
		if (drop && count == null) {
			click(client, menu, source, 1, ContainerInput.THROW);
		} else if (drop) {
			for (int i = 0; i < count && menu.getSlot(source).hasItem(); i++) {
				click(client, menu, source, 0, ContainerInput.THROW);
			}
		} else if (to == null) {
			click(client, menu, source, 0, ContainerInput.QUICK_MOVE);
		} else if (target != source) {
			click(client, menu, source, 0, ContainerInput.PICKUP);
			if (count == null) {
				click(client, menu, target, 0, ContainerInput.PICKUP);
			} else {
				for (int i = 0; i < count && !menu.getCarried().isEmpty(); i++) {
					click(client, menu, target, 1, ContainerInput.PICKUP);
				}
			}
			// Whatever is left goes back where the stack came from.
			if (!menu.getCarried().isEmpty()) {
				click(client, menu, source, 0, ContainerInput.PICKUP);
			}
		}
		return null;
	}

	/** Checked before picking anything up: a stack left on the cursor is lost from sight and blocks every later move. */
	private static String cannotPut(Slot source, Slot target, Integer count) {
		ItemStack stack = source.getItem();
		if (!target.mayPlace(stack)) {
			return "That slot does not take this item.";
		}
		if (target.hasItem() && !ItemStack.isSameItemSameComponents(target.getItem(), stack)) {
			return "That slot holds something else. Move it away first.";
		}
		int room = target.getMaxStackSize(stack) - target.getItem().getCount();
		if (room <= 0) {
			return "That slot is full.";
		}
		boolean leftOver = room < stack.getCount() || count != null && count < stack.getCount();
		if (leftOver && !source.mayPlace(stack)) {
			return "From this slot only the whole stack can be taken.";
		}
		return null;
	}

	/** From the numbering of the inventory (hotbar first, then armor after the main part) to that of its menu. */
	private static int inventorySlot(int slot) {
		if (slot < 0 || slot > 40) {
			return -1;
		}
		if (slot < 9) {
			return 36 + slot;
		}
		if (slot < 36) {
			return slot;
		}
		return slot == 40 ? 45 : 44 - slot;
	}

	private static void click(Minecraft client, AbstractContainerMenu menu, int slot, int button, ContainerInput input) {
		client.gameMode.handleContainerInput(menu.containerId, slot, button, input, client.player);
	}
}
