package minecraftmcp;

import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalNear;
import com.google.gson.JsonObject;
import java.util.stream.IntStream;
import net.minecraft.client.Minecraft;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** Fights one seen creature until it dies, then picks up what it dropped. */
final class AttackTask extends Task {
	private static final float LOW_HEALTH = 6;
	private static final int TICKS_UNSEEN = 20 * 3;
	private static final int TICKS_TO_FIGHT = 20 * 60;
	private static final int TICKS_FOR_DROPS = 30;
	private static final int TICKS_TO_COLLECT = 20 * 8;

	private final LivingEntity target;
	private Vec3 lastSeen;
	private int ticks;
	private int unseen;
	private int dead;

	private final Eyes eyes;

	AttackTask(Eyes eyes, LivingEntity target) {
		this.eyes = eyes;
		this.target = target;
	}

	static String key(int entity) {
		return "attack " + entity;
	}

	@Override
	String key() {
		return key(target.getId());
	}

	@Override
	boolean digging() {
		return false;
	}

	/** Getting hit is part of a fight. It ends when health runs low. */
	@Override
	boolean stopsOnDamage() {
		return false;
	}

	@Override
	JsonObject describe() {
		JsonObject action = new JsonObject();
		action.addProperty("attack", target.getId());
		return action;
	}

	@Override
	void start() {
		lastSeen = target.position();
		holdWeapon(client);
	}

	/** The hardest hitting thing in the hotbar. */
	static void holdWeapon(Minecraft client) {
		var inventory = client.player.getInventory();
		// A sword also hits whoever stands next to the target, so it stays away while there are other players.
		boolean alone = client.level.players().size() == 1;
		IntStream.range(0, 9).boxed()
				.filter(slot -> alone || !inventory.getItem(slot).is(ItemTags.SWORDS))
				.max(java.util.Comparator.<Integer>comparingDouble(slot -> damage(inventory.getItem(slot)))
						.thenComparing(slot -> slot == inventory.getSelectedSlot()))
				.ifPresent(inventory::setSelectedSlot);
	}

	@Override
	void report(JsonObject reply) {
		reply.addProperty("killed", dead > 0);
	}

	@Override
	String tick() {
		if (dead > 0) {
			return collect();
		}
		if (target.isDeadOrDying()) {
			// Dying where it cannot be seen says nothing about where it is or what it dropped.
			return eyes.sees(target) ? collect() : "lost sight of it";
		}
		if (client.player.getHealth() <= LOW_HEALTH) {
			return "health is low";
		}
		if (++ticks > TICKS_TO_FIGHT) {
			return "gave up after a minute";
		}
		if (!target.isRemoved() && eyes.sees(target)) {
			unseen = 0;
			lastSeen = target.position();
		} else if (++unseen > TICKS_UNSEEN) {
			return "lost sight of it";
		}
		Vec3 point = unseen == 0 ? aimAt(target) : null;
		if (point != null) {
			stopWalking();
			lookAt(point);
			// With another player around, a sword that could not be swapped away is not swung.
			if (client.level.players().size() > 1 && client.player.getMainHandItem().is(ItemTags.SWORDS)) {
				return "a sword could hurt other players, keep something else in the hotbar";
			}
			if (client.player.getAttackStrengthScale(0) >= 1) {
				client.gameMode.attack(client.player, target);
			}
			return null;
		}
		// Only where it was last seen: the game knows where it is behind a wall, the model must not.
		if (!walking() || ticks % 10 == 0) {
			walkTo(new GoalNear(net.minecraft.core.BlockPos.containing(lastSeen), 1));
		}
		return null;
	}

	private String collect() {
		if (++dead == 1) {
			lastSeen = target.position();
			stopWalking();
		}
		if (dead < TICKS_FOR_DROPS) {
			return null;
		}
		ItemEntity drop = null;
		for (var entity : client.level.entitiesForRendering()) {
			if (entity instanceof ItemEntity item && item.position().closerThan(lastSeen, 3) && eyes.sees(item)) {
				drop = item;
			}
		}
		if (drop == null || dead > TICKS_TO_COLLECT) {
			return "done";
		}
		if (!walking()) {
			walkTo(new GoalBlock(drop.blockPosition()));
		}
		return null;
	}

	private static double damage(ItemStack stack) {
		double[] damage = {0};
		stack.forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
			if (attribute.equals(Attributes.ATTACK_DAMAGE)) {
				damage[0] += modifier.amount();
			}
		});
		return damage[0];
	}
}
