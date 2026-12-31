package autosteve;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.StackedContents;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;

/** Picks a recipe the player has unlocked, as the recipe book shows it. */
final class Crafting {
	private Crafting() {
	}

	/** @return the task, or a string saying why the item cannot be crafted */
	static Object plan(Minecraft client, Eyes eyes, String id, int count) {
		var book = client.player.getRecipeBook();
		var known = book.getCollections().stream()
				.flatMap(collection -> collection.getRecipes().stream())
				.filter(holder -> book.contains(holder) && holder.value() instanceof CraftingRecipe
						&& holder.value().canCraftInDimensions(3, 3)
						&& BuiltInRegistries.ITEM.getKey(holder.value().getResultItem(client.level.registryAccess()).getItem())
								.toString().equals(id))
				.toList();
		if (known.isEmpty()) {
			return "There is no unlocked recipe for " + id + ".";
		}
		StackedContents carried = new StackedContents();
		client.player.getInventory().fillStackedContents(carried);
		RecipeHolder<?> recipe = known.stream().filter(holder -> carried.canCraft(holder.value(), null)).findFirst().orElse(null);
		if (recipe == null) {
			return "You are missing ingredients for " + id + ".";
		}
		if (recipe.value().canCraftInDimensions(2, 2)) {
			return new CraftTask(id, count, recipe, null);
		}
		BlockPos table = eyes.nearestRemembered("minecraft:crafting_table");
		if (table == null) {
			return "This needs a crafting table, and none has been seen. Look for one, or place one first.";
		}
		return new CraftTask(id, count, recipe, table);
	}
}
