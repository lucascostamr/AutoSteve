package autosteve;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.Comparator;
import java.util.Locale;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModMetadata;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/** What the game itself says about the installed mods, the controls and the player's items. Client thread only. */
final class Pack {
	private final Minecraft client;

	private final Keys approvals;

	Pack(Minecraft client, Keys approvals) {
		this.client = client;
		this.approvals = approvals;
	}

	JsonObject mods(String query) {
		JsonArray mods = new JsonArray();
		FabricLoader.getInstance().getAllMods().stream()
				.filter(mod -> mod.getContainingMod().isEmpty()) // libraries packed inside other mods are noise
				.map(ModContainer::getMetadata)
				.filter(mod -> !mod.containsCustomValue("fabric-api:module-lifecycle")) // the parts of Fabric API
				.filter(mod -> matches(query, mod.getId(), mod.getName(), mod.getDescription()))
				.sorted(Comparator.comparing(ModMetadata::getId))
				.forEach(mod -> {
					JsonObject entry = new JsonObject();
					entry.addProperty("id", mod.getId());
					entry.addProperty("name", mod.getName());
					entry.addProperty("version", mod.getVersion().getFriendlyString());
					// Descriptions of a whole modpack would be thousands of words, so only for a search.
					if (!query.isEmpty()) {
						String description = mod.getDescription();
						entry.addProperty("description", description.length() > 200 ? description.substring(0, 200) : description);
					}
					mods.add(entry);
				});
		JsonObject reply = new JsonObject();
		reply.add("mods", mods);
		return reply;
	}

	JsonObject keys(String query) {
		JsonArray keys = new JsonArray();
		for (KeyMapping mapping : client.options.keyMappings) {
			String id = mapping.getName();
			String name = Component.translatable(id).getString();
			String category = Component.translatable(mapping.getCategory()).getString();
			if (!matches(query, id, name, category)) {
				continue;
			}
			JsonObject entry = new JsonObject();
			entry.addProperty("id", id);
			entry.addProperty("name", name);
			if (!mapping.isUnbound()) {
				entry.addProperty("key", mapping.getTranslatedKeyMessage().getString());
			}
			if (approvals.approved(id)) {
				entry.addProperty("approved", true);
			}
			keys.add(entry);
		}
		JsonObject reply = new JsonObject();
		reply.add("keys", keys);
		return reply;
	}

	JsonObject inventory() {
		Inventory inventory = client.player.getInventory();
		JsonArray slots = new JsonArray();
		for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (!stack.isEmpty()) {
				JsonObject entry = new JsonObject();
				entry.addProperty("slot", slot);
				describe(stack, entry);
				slots.add(entry);
			}
		}
		JsonObject reply = new JsonObject();
		reply.addProperty("selected_slot", inventory.selected);
		reply.add("items", slots);
		return reply;
	}

	JsonObject itemInfo(int slot) {
		Inventory inventory = client.player.getInventory();
		if (slot < 0 || slot >= inventory.getContainerSize() || inventory.getItem(slot).isEmpty()) {
			return Tools.error("There is no item in that slot.");
		}
		ItemStack stack = inventory.getItem(slot);
		JsonObject reply = new JsonObject();
		describe(stack, reply);
		JsonArray tooltip = new JsonArray();
		Screen.getTooltipFromItem(client, stack).forEach(line -> tooltip.add(line.getString()));
		reply.add("tooltip_untrusted", tooltip);
		return reply;
	}

	/** Names given by players are marked, since anyone can write anything in them. */
	static void describe(ItemStack stack, JsonObject entry) {
		entry.addProperty("item", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
		entry.addProperty(stack.has(DataComponents.CUSTOM_NAME) ? "name_untrusted" : "name", stack.getHoverName().getString());
		entry.addProperty("count", stack.getCount());
		if (stack.getMaxDamage() > 0) {
			entry.addProperty("durability_left", stack.getMaxDamage() - stack.getDamageValue());
		}
	}

	private static boolean matches(String query, String... texts) {
		String wanted = query.toLowerCase(Locale.ROOT);
		for (String text : texts) {
			if (text.toLowerCase(Locale.ROOT).contains(wanted)) {
				return true;
			}
		}
		return false;
	}
}
