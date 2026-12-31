package autosteve;

import net.fabricmc.api.ClientModInitializer;
import net.minecraft.client.Minecraft;

/** Runs the game tests once the game is up, then quits. */
public final class TestRunner implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ClientGameTestContext game = new ClientGameTestContext();
		Thread tests = new Thread(() -> {
			try {
				game.waitFor(client -> client.screen != null && client.getOverlay() == null, 20 * 120);
				game.runOnClient(client -> {
					client.options.pauseOnLostFocus = true; // the default, whatever an earlier run saved
					client.options.renderDistance().set(8);
				});
				new PlayGameTest().runTest(game);
			} catch (Throwable e) {
				e.printStackTrace(System.out);
				System.out.println("Timed out or failed: went wrong");
			}
			Minecraft.getInstance().stop();
		}, "game tests");
		tests.setDaemon(true);
		tests.start();
	}
}
