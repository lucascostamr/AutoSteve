package autosteve;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import javax.imageio.ImageIO;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Menus that are not made of buttons, like a modded battle menu: the model looks at a picture and clicks on it. */
class ScreenTests extends GameSuite {
	/** A red area that only takes clicks, with no widget behind it. */
	private static final class Tiles extends Screen {
		private final List<Integer> clicks = new ArrayList<>();
		/** Set when drawn, as many modded buttons do: without it a click is ignored. */
		private boolean hovered;

		private Tiles() {
			super(Component.literal("tiles"));
		}

		@Override
		public boolean isPauseScreen() {
			return false;
		}

		@Override
		public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
			super.render(graphics, mouseX, mouseY, delta);
			graphics.fill(30, 20, 70, 40, 0xFFFF0000);
			hovered = mouseX >= 30 && mouseX < 70 && mouseY >= 20 && mouseY < 40;
		}

		@Override
		public boolean mouseClicked(double x, double y, int button) {
			if (hovered && x >= 30 && x < 70 && y >= 20 && y < 40) {
				clicks.add(button);
			}
			return true;
		}
	}

	void run() {
		test("without a menu there is nothing to capture or click", this::needsAMenu);
		test("the model finds an area in a screenshot and clicks it", this::clicksWhatItSees);
		test("clicking needs control", this::needsControl);
		test("the chat is never clicked", this::neverClicksChat);
	}

	private void needsAMenu() {
		check(call("screenshot", "{}").error(), "captured the world");
		check(call("click", "{\"x\":1,\"y\":1}").error(), "clicked without a menu");
	}

	private void clicksWhatItSees() {
		Tiles tiles = new Tiles();
		game.setScreen(() -> tiles);
		game.waitTicks(10);
		McpClient.Result shot = call("screenshot", "{}");
		check(!shot.error() && shot.image() != null, shot);
		BufferedImage picture = decode(shot.image());
		check(picture.getWidth() == shot.json().get("width").getAsInt() && picture.getWidth() <= 640, shot);
		int[] red = centreOfRed(picture);
		check(!call("click", "{\"x\":" + red[0] + ",\"y\":" + red[1] + "}").error(), "not clicked");
		check(!call("click", "{\"x\":" + red[0] + ",\"y\":" + red[1] + ",\"right\":true}").error(), "not right clicked");
		check(tiles.clicks.equals(List.of(0, 1)), tiles.clicks);
		check(call("click", "{\"x\":100000,\"y\":1}").error(), "clicked outside the picture");
		game.setScreen(() -> null);
	}

	private void needsControl() {
		Tiles tiles = new Tiles();
		game.getInput().pressKey(InputConstants.KEY_K);
		game.setScreen(() -> tiles);
		game.waitTicks(10);
		McpClient.Result refused = call("click", "{\"x\":50,\"y\":50}");
		check(refused.error() && refused.text().contains("control"), refused);
		check(!call("screenshot", "{}").error(), "looking needs no control");
		game.setScreen(() -> null);
		game.getInput().pressKey(InputConstants.KEY_K);
	}

	private void neverClicksChat() {
		game.setScreen(() -> new ChatScreen(""));
		game.waitTicks(5);
		McpClient.Result refused = call("click", "{\"x\":10,\"y\":10}");
		check(refused.error() && refused.text().contains("user"), refused);
		game.setScreen(() -> null);
	}

	private static BufferedImage decode(String png) {
		try {
			return ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(png)));
		} catch (IOException e) {
			throw new AssertionError(e);
		}
	}

	private static int[] centreOfRed(BufferedImage picture) {
		long x = 0;
		long y = 0;
		long count = 0;
		for (int column = 0; column < picture.getWidth(); column++) {
			for (int row = 0; row < picture.getHeight(); row++) {
				int rgb = picture.getRGB(column, row);
				if ((rgb >> 16 & 255) > 240 && (rgb >> 8 & 255) < 10 && (rgb & 255) < 10) {
					x += column;
					y += row;
					count++;
				}
			}
		}
		check(count > 100, "the red area is not in the picture");
		return new int[] {(int) (x / count), (int) (y / count)};
	}
}
