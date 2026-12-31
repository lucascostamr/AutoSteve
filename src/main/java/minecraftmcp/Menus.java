package minecraftmcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;

/** The open menu, as far as the game knows what is on it. Client thread only. */
final class Menus {
	private final Minecraft client;

	Menus(Minecraft client) {
		this.client = client;
	}

	JsonObject read() {
		JsonObject reply = new JsonObject();
		Screen screen = client.gui.screen();
		if (screen == null) {
			reply.add("screen", JsonNull.INSTANCE);
			return reply;
		}
		JsonObject read = new JsonObject();
		read.addProperty("title_untrusted", screen.getTitle().getString());
		read.addProperty("kind", screen.getClass().getSimpleName());
		JsonArray buttons = new JsonArray();
		labels(screen, buttons);
		read.add("buttons_untrusted", buttons);
		if (screen instanceof AbstractContainerScreen<?> container) {
			JsonArray slots = new JsonArray();
			for (Slot slot : container.getMenu().slots) {
				if (slot.hasItem()) {
					JsonObject entry = new JsonObject();
					entry.addProperty("menu_slot", slot.index);
					Pack.describe(slot.getItem(), entry);
					slots.add(entry);
				}
			}
			read.add("items", slots);
			read.addProperty("slot_count", container.getMenu().slots.size());
		}
		reply.add("screen", read);
		return reply;
	}

	/** Closes anything but the menus that pause the game, which are the user's. */
	JsonObject close() {
		Screen screen = client.gui.screen();
		if (screen != null && screen.isPauseScreen()) {
			return Tools.error("This is the user's game menu. Ask them to close it.");
		}
		if (screen instanceof AbstractContainerScreen<?>) {
			client.player.closeContainer();
		} else if (screen != null) {
			client.gui.setScreen(null);
		}
		return read();
	}

	private static void labels(ContainerEventHandler parent, JsonArray labels) {
		for (GuiEventListener child : parent.children()) {
			if (child instanceof AbstractWidget widget && widget.visible && !widget.getMessage().getString().isEmpty()) {
				labels.add(widget.getMessage().getString());
			}
			if (child instanceof ContainerEventHandler inner) {
				labels(inner, labels);
			}
		}
	}
}
