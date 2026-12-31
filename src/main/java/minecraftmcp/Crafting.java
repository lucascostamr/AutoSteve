package minecraftmcp;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.StackedItemContents;
import net.minecraft.world.item.crafting.display.RecipeDisplay;
import net.minecraft.world.item.crafting.display.RecipeDisplayEntry;
import net.minecraft.world.item.crafting.display.ShapedCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.ShapelessCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;

/** Picks a recipe the player has unlocked, as the recipe book shows it. */
final class Crafting {
	private Crafting() {
	}

	/** @return the task, or a string saying why the item cannot be crafted */
	static Object plan(Minecraft client, Eyes eyes, String item, int count) {
		String id = item.contains(":") ? item : "minecraft:" + item;
		var context = SlotDisplayContext.fromLevel(client.level);
		var known = client.player.getRecipeBook().getCollections().stream()
				.flatMap(collection -> collection.getRecipes().stream())
				.filter(entry -> fits(entry.display(), 3) && entry.resultItems(context).stream()
						.anyMatch(result -> BuiltInRegistries.ITEM.getKey(result.getItem()).toString().equals(id)))
				.toList();
		if (known.isEmpty()) {
			return "There is no unlocked recipe for " + id + ".";
		}
		StackedItemContents carried = new StackedItemContents();
		client.player.getInventory().fillStackedContents(carried);
		RecipeDisplayEntry recipe = known.stream().filter(entry -> entry.canCraft(carried)).findFirst().orElse(null);
		if (recipe == null) {
			return "You are missing ingredients for " + id + ".";
		}
		if (fits(recipe.display(), 2)) {
			return new CraftTask(id, count, recipe, null);
		}
		BlockPos table = eyes.nearestRemembered("minecraft:crafting_table");
		if (table == null) {
			return "This needs a crafting table, and none has been seen. Look for one, or place one first.";
		}
		return new CraftTask(id, count, recipe, table);
	}

	/** Whether the recipe can be laid out on a square grid of this side. */
	private static boolean fits(RecipeDisplay display, int side) {
		return switch (display) {
			case ShapedCraftingRecipeDisplay shaped -> shaped.width() <= side && shaped.height() <= side;
			case ShapelessCraftingRecipeDisplay shapeless -> shapeless.ingredients().size() <= side * side;
			default -> false;
		};
	}
}
