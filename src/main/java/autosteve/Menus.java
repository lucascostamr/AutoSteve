package autosteve;

import net.minecraft.client.gui.screens.reporting.AbstractReportScreen;
import net.minecraft.client.gui.screens.social.SocialInteractionsScreen;
import net.minecraft.client.gui.screens.inventory.JigsawBlockEditScreen;
import net.minecraft.client.gui.screens.inventory.StructureBlockEditScreen;
import java.util.concurrent.CompletableFuture;
import autosteve.mixin.MouseHandlerAccessor;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.Window;
import java.io.IOException;
import java.util.Base64;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.ShareToLanScreen;
import net.minecraft.client.gui.screens.inventory.AbstractCommandBlockEditScreen;
import net.minecraft.client.gui.screens.inventory.BookEditScreen;
import net.minecraft.client.gui.screens.inventory.BookViewScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.client.gui.screens.packs.PackSelectionScreen;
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
		Screen screen = client.screen;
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

	private static final int PICTURE_WIDTH = 640;

	/** A picture of the open menu, for what cannot be read as text. Only a menu: the world is seen with look. */
	JsonObject screenshot() {
		if (client.screen == null) {
			return Tools.error("No menu is open. Use look to see the world.");
		}
		try (NativeImage full = Screenshot.takeScreenshot(client.getMainRenderTarget());
				NativeImage small = new NativeImage(pictureWidth(), pictureHeight(), false)) {
			full.resizeSubRectTo(0, 0, full.getWidth(), full.getHeight(), small);
			JsonObject reply = new JsonObject();
			reply.addProperty("width", small.getWidth());
			reply.addProperty("height", small.getHeight());
			reply.addProperty(McpServer.IMAGE, Base64.getEncoder().encodeToString(small.asByteArray()));
			return reply;
		} catch (IOException e) {
			return Tools.error("The picture could not be made.");
		}
	}

	/** A click that waits for the game to draw a frame with the cursor on the spot. */
	private record Pending(Screen screen, int x, int y, boolean right, CompletableFuture<JsonObject> reply) {
	}

	private static final int TICKS_TO_HOVER = 2;

	private Pending pending;
	private int hovered;

	/** Clicks a point of the open menu, given in the pixels of screenshot. */
	CompletableFuture<JsonObject> click(int x, int y, boolean right) {
		String refusal = cannotClick(x, y);
		if (pending != null) {
			refusal = "The last click is still on its way.";
		}
		if (refusal != null) {
			return CompletableFuture.completedFuture(Tools.error(refusal));
		}
		pending = new Pending(client.screen, x, y, right, new CompletableFuture<>());
		hovered = 0;
		// Many buttons only take a click once they have been drawn with the cursor over them.
		moveCursor(x, y);
		return pending.reply();
	}

	/** @param userInControl whether the user has taken over since the click was asked for */
	void tick(boolean userInControl) {
		if (pending == null || ++hovered < TICKS_TO_HOVER && !userInControl) {
			return;
		}
		Pending click = pending;
		pending = null;
		click.reply().complete(userInControl ? Tools.error("The user took over.")
				: client.screen != click.screen() ? Tools.error("The menu changed before the click. Take a screenshot.")
				: press(click));
	}

	private String cannotClick(int x, int y) {
		if (client.screen == null) {
			return "No menu is open.";
		}
		if (usersOnly(client.screen)) {
			return "This menu is only for the user to click. Ask them to do it, or close_screen.";
		}
		if (client.getWindow().getScreenWidth() == 0 || client.getWindow().getScreenHeight() == 0) {
			return "The game window is minimized. Ask the user to restore it.";
		}
		return x < 0 || y < 0 || x >= pictureWidth() || y >= pictureHeight() ? "That is outside the picture of screenshot." : null;
	}

	private void moveCursor(int x, int y) {
		MouseHandlerAccessor mouse = (MouseHandlerAccessor) client.mouseHandler;
		Window window = client.getWindow();
		mouse.setXpos((x + 0.5) * window.getScreenWidth() / pictureWidth());
		mouse.setYpos((y + 0.5) * window.getScreenHeight() / pictureHeight());
	}

	private JsonObject press(Pending click) {
		// Checked again, and the cursor put back, since the window and the real mouse may have moved meanwhile.
		String refusal = cannotClick(click.x(), click.y());
		if (refusal != null) {
			return Tools.error(refusal);
		}
		moveCursor(click.x(), click.y());
		MouseHandlerAccessor mouse = (MouseHandlerAccessor) client.mouseHandler;
		int button = click.right() ? InputConstants.MOUSE_BUTTON_RIGHT : InputConstants.MOUSE_BUTTON_LEFT;
		mouse.press(client.getWindow().getWindow(), button, InputConstants.PRESS, 0);
		mouse.press(client.getWindow().getWindow(), button, InputConstants.RELEASE, 0);
		// A menu that closes without saying it took the click would let it through to the world.
		while (client.options.keyAttack.consumeClick() || client.options.keyUse.consumeClick()) {
			// thrown away
		}
		JsonObject reply = new JsonObject();
		reply.addProperty("clicked", true);
		if (client.screen == null) {
			reply.add("screen", JsonNull.INSTANCE);
		} else {
			reply.addProperty("screen", client.screen.getClass().getSimpleName());
		}
		return reply;
	}

	/**
	 * Chat and books hold text that runs commands when clicked, and the rest can confirm such a command, change
	 * settings or leave the game. Screens of mods that extend these are covered too.
	 */
	private static boolean usersOnly(Screen screen) {
		return screen instanceof ChatScreen || screen instanceof BookViewScreen || screen instanceof BookEditScreen
				|| screen instanceof ConfirmScreen || screen instanceof ConfirmLinkScreen || screen instanceof PauseScreen
				|| screen instanceof OptionsScreen || screen instanceof OptionsSubScreen
				|| screen instanceof PackSelectionScreen || screen instanceof ShareToLanScreen || screen instanceof DeathScreen
				|| screen instanceof AbstractCommandBlockEditScreen || screen instanceof StructureBlockEditScreen
				|| screen instanceof JigsawBlockEditScreen || screen instanceof SocialInteractionsScreen
				|| screen instanceof AbstractReportScreen<?>;
	}

	private int pictureWidth() {
		return Math.min(PICTURE_WIDTH, client.getMainRenderTarget().width);
	}

	private int pictureHeight() {
		var target = client.getMainRenderTarget();
		return Math.max(1, target.height * pictureWidth() / target.width);
	}

	/** Closes anything but the menus that pause the game, which are the user's. */
	JsonObject close() {
		Screen screen = client.screen;
		if (screen != null && screen.isPauseScreen()) {
			return Tools.error("This is the user's game menu. Ask them to close it.");
		}
		if (screen instanceof AbstractContainerScreen<?>) {
			client.player.closeContainer();
		} else if (screen != null) {
			client.setScreen(null);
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
