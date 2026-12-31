package autosteve;

import java.util.function.Function;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

/** A new flat world that stays the same: no weather, daylight cycle or spawning. */
final class TestSingleplayerContext implements AutoCloseable {
	private final ClientGameTestContext game;

	TestSingleplayerContext(ClientGameTestContext game) {
		this.game = game;
		game.runOnClient(client -> client.createWorldOpenFlows().createFreshLevel("test" + System.currentTimeMillis(),
				new LevelSettings("test", GameType.CREATIVE, false, Difficulty.NORMAL, true, new GameRules(),
						WorldDataConfiguration.DEFAULT),
				new WorldOptions(1, false, false),
				registries -> registries.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value()
						.createWorldDimensions(),
				client.screen));
		game.waitFor(client -> client.player != null && client.screen == null, 20 * 120);
		for (String rule : new String[] {"doDaylightCycle", "doWeatherCycle", "doMobSpawning"}) {
			getServer().runCommand("gamerule " + rule + " false");
		}
		getServer().runCommand("time set noon");
		getServer().runCommand("kill @e[type=!player]");
	}

	interface Builder {
		TestSingleplayerContext create();
	}

	Server getServer() {
		return new Server();
	}

	Connection getConnection() {
		return new Connection();
	}

	@Override
	public void close() {
		game.runOnClient(client -> {
			client.level.disconnect();
			client.disconnect();
			client.setScreen(new TitleScreen());
		});
		game.waitTicks(20);
	}

	final class Server {
		<T> T computeOnServer(Function<MinecraftServer, T> task) {
			MinecraftServer server = game.computeOnClient(client -> client.getSingleplayerServer());
			return server.submit(() -> task.apply(server)).join();
		}

		void runCommand(String command) {
			computeOnServer(server -> {
				var source = server.createCommandSourceStack();
				// A command this version does not know would otherwise do nothing, and a test would check nothing.
				if (server.getCommands().getDispatcher().parse(command, source).getReader().canRead()) {
					throw new AssertionError("Not a command here: " + command);
				}
				server.getCommands().performPrefixedCommand(source, command);
				return null;
			});
			game.waitTicks(1);
		}
	}

	final class Connection {
		void waitForChunksRender() {
			game.waitTicks(100);
		}
	}
}
