package autosteve;

import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.screens.Screen;

/**
 * Drives the game from the test thread. A small stand-in for Fabric's client game test API, which does not exist for
 * this Minecraft version; it has only what these tests use. Unlike the original it does not hold the game still
 * between calls.
 */
final class ClientGameTestContext {
	static final int NO_TIMEOUT = Integer.MAX_VALUE;
	private static final long STUCK_AFTER_MILLIS = 120_000;

	private final Object ticked = new Object();
	private long ticks;

	ClientGameTestContext() {
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			synchronized (ticked) {
				ticks++;
				ticked.notifyAll();
			}
		});
	}

	<T> T computeOnClient(Function<Minecraft, T> task) {
		Minecraft client = Minecraft.getInstance();
		return client.submit(() -> task.apply(client)).join();
	}

	void runOnClient(Consumer<Minecraft> task) {
		computeOnClient(client -> {
			task.accept(client);
			return null;
		});
	}

	void waitTicks(int count) {
		long deadline = System.currentTimeMillis() + STUCK_AFTER_MILLIS;
		synchronized (ticked) {
			for (long until = ticks + count; ticks < until;) {
				if (System.currentTimeMillis() > deadline) {
					throw new AssertionError("Timed out: the game stopped ticking");
				}
				try {
					ticked.wait(1000);
				} catch (InterruptedException e) {
					throw new AssertionError(e);
				}
			}
		}
	}

	void waitFor(Predicate<Minecraft> condition, int timeoutTicks) {
		for (int tick = 0; !computeOnClient(condition::test); tick++) {
			if (tick >= timeoutTicks) {
				throw new AssertionError("Timed out waiting");
			}
			waitTicks(1);
		}
	}

	void waitFor(Predicate<Minecraft> condition) {
		waitFor(condition, 200);
	}

	void setScreen(java.util.function.Supplier<Screen> screen) {
		runOnClient(client -> client.setScreen(screen.get()));
		waitTicks(1);
	}

	TestSingleplayerContext.Builder worldBuilder() {
		return () -> new TestSingleplayerContext(this);
	}

	Input getInput() {
		return new Input();
	}

	/** Keys go through the same handler as the real keyboard's. */
	final class Input {
		void holdKey(Function<Options, KeyMapping> mapping) {
			holdKey(code(mapping));
		}

		void releaseKey(Function<Options, KeyMapping> mapping) {
			releaseKey(code(mapping));
		}

		void holdKeyFor(Function<Options, KeyMapping> mapping, int count) {
			holdKeyFor(code(mapping), count);
		}

		private int code(Function<Options, KeyMapping> mapping) {
			return computeOnClient(client -> InputConstants.getKey(mapping.apply(client.options).saveString()).getValue());
		}

		void pressKey(int key) {
			holdKey(key);
			waitTicks(1);
			releaseKey(key);
			waitTicks(1);
		}

		void holdKey(int key) {
			send(key, InputConstants.PRESS);
		}

		void releaseKey(int key) {
			send(key, InputConstants.RELEASE);
		}

		void holdKeyFor(int key, int count) {
			holdKey(key);
			waitTicks(count);
			releaseKey(key);
		}

		private void send(int key, int action) {
			runOnClient(client -> client.keyboardHandler.keyPress(client.getWindow().getWindow(), key, 0, action, 0));
		}
	}
}
