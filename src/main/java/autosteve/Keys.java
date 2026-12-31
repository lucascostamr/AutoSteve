package autosteve;

import com.mojang.brigadier.arguments.StringArgumentType;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import autosteve.mixin.KeyMappingAccessor;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Which controls the user approved for the model, and pressing them. Client thread only. */
final class Keys {
	private static final Logger LOG = LoggerFactory.getLogger("autosteve");
	/** Long enough for mods that check whether a key is held, not only whether it was clicked. */
	private static final int HELD_TICKS = 2;

	private final Minecraft client;
	private final KeyMapping controlKey;
	private final Path file = FabricLoader.getInstance().getConfigDir().resolve("autosteve-keys.txt");
	private final Set<String> approved = new TreeSet<>();
	private KeyMapping held;
	private int heldFor;
	private boolean wasDown;

	Keys(Minecraft client, KeyMapping controlKey) {
		this.client = client;
		this.controlKey = controlKey;
		try {
			approved.addAll(Files.readAllLines(file, StandardCharsets.UTF_8));
		} catch (NoSuchFileException e) {
			// nothing approved yet
		} catch (IOException e) {
			LOG.warn("Could not read {}, so no key is approved", file, e);
		}
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) -> dispatcher.register(
				ClientCommandManager.literal("autosteve")
						.then(command("allow", true))
						.then(command("deny", false))
						.then(ClientCommandManager.literal("list").executes(run -> {
							run.getSource().sendFeedback(Component.literal(
									approved.isEmpty() ? "No key is approved." : String.join(", ", approved)));
							return 1;
						}))));
	}

	private com.mojang.brigadier.builder.LiteralArgumentBuilder<net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource> command(
			String name, boolean allow) {
		return ClientCommandManager.literal(name).then(ClientCommandManager.argument("id", StringArgumentType.greedyString())
				.suggests((run, suggestions) -> {
					Arrays.stream(client.options.keyMappings).map(KeyMapping::getName)
							.filter(id -> id.startsWith(suggestions.getRemaining())).forEach(suggestions::suggest);
					return suggestions.buildFuture();
				})
				.executes(run -> {
					run.getSource().sendFeedback(Component.literal(set(StringArgumentType.getString(run, "id"), allow)));
					return 1;
				}));
	}

	/** @return what happened, for the user */
	private String set(String id, boolean allow) {
		KeyMapping mapping = mapping(id);
		if (mapping == null) {
			return "There is no control called " + id + ".";
		}
		if (allow && reserved(mapping)) {
			return id + " cannot be approved: moving, chat and handing over control stay yours.";
		}
		if (allow) {
			approved.add(id);
		} else {
			approved.remove(id);
		}
		try {
			Files.write(file, approved, StandardCharsets.UTF_8);
		} catch (IOException e) {
			LOG.warn("Could not save {}", file, e);
			return "Changed for now, but it could not be saved.";
		}
		return id + (allow ? " is now approved for the AI." : " is no longer approved.");
	}

	boolean approved(String id) {
		return approved.contains(id);
	}

	/** @return why it was not pressed, or null */
	String press(String id) {
		KeyMapping mapping = mapping(id);
		if (mapping == null) {
			return "There is no control with that id. See keys.";
		}
		if (reserved(mapping)) {
			return "That control is reserved for the user.";
		}
		if (!approved(id)) {
			return "The user has not approved this key. Ask them to type /autosteve allow " + id + " in the game.";
		}
		if (client.screen != null) {
			return "A menu is open, so controls do nothing. Use close_screen first.";
		}
		release();
		held = mapping;
		heldFor = 0;
		wasDown = mapping.isDown();
		KeyMappingAccessor accessor = (KeyMappingAccessor) mapping;
		accessor.setClickCount(accessor.getClickCount() + 1);
		mapping.setDown(true);
		return null;
	}

	void tick() {
		if (held != null && ++heldFor > HELD_TICKS) {
			release();
		}
	}

	void release() {
		if (held != null) {
			held.setDown(false);
			// With "toggle" on, letting go does nothing and only a second press puts the key back.
			if (held.isDown() != wasDown) {
				held.setDown(true);
			}
			held = null;
		}
	}

	private KeyMapping mapping(String id) {
		return Arrays.stream(client.options.keyMappings).filter(mapping -> mapping.getName().equals(id)).findFirst().orElse(null);
	}

	/** Never pressed for the model, whatever the file says. */
	private boolean reserved(KeyMapping mapping) {
		Options keys = client.options;
		return Stream.of(controlKey, keys.keyUp, keys.keyDown, keys.keyLeft, keys.keyRight, keys.keyJump, keys.keyShift,
				keys.keySprint, keys.keyChat, keys.keyCommand).anyMatch(reserved -> reserved == mapping);
	}
}
