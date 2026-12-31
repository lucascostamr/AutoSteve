package autosteve;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

public final class AutoSteve implements ClientModInitializer {
	private static Pilot pilot;

	public static boolean modelInControl() {
		return pilot != null && !pilot.userInControl();
	}

	@Override
	public void onInitializeClient() {
		Minecraft client = Minecraft.getInstance();
		Eyes eyes = new Eyes(client);
		pilot = new Pilot(client, new Defense(client, eyes));
		KeyMapping controlKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.autosteve.control",
				InputConstants.KEY_K, KeyMapping.Category.register(Identifier.fromNamespaceAndPath("autosteve", "main"))));
		Keys keys = new Keys(client, controlKey);
		Tools tools = new Tools(pilot, eyes, keys, controlKey, client);
		ClientTickEvents.END_CLIENT_TICK.register(ticked -> {
			while (controlKey.consumeClick()) {
				if (ticked.player != null) {
					pilot.toggleControl();
				}
			}
			if (pilot.userInControl()) {
				keys.release();
			}
			keys.tick();
			tools.tick();
			pilot.tick();
		});
		new McpServer(client, tools);
	}

	/** For the mixin. */
	public static boolean stopBowFromFiring() {
		return ShootTask.stopFiring();
	}
}
