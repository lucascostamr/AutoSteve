package minecraftmcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.phys.Vec3;

/**
 * Hostile mobs. The model takes seconds to react, so striking one that is within reach does not wait for it.
 * Client thread only.
 */
final class Defense {
	private static final int THREAT_RANGE = 12;

	private final Minecraft client;
	private final Eyes eyes;

	Defense(Minecraft client, Eyes eyes) {
		this.client = client;
		this.eyes = eyes;
	}

	/** @param idle whether nothing else is using the hands, so the weapon can be chosen */
	void tick(boolean idle) {
		if (client.gui.screen() != null || client.player.isUsingItem() || client.player.isDeadOrDying()) {
			return;
		}
		for (Entity entity : client.level.entitiesForRendering()) {
			if (!hostile(entity) || Task.aimAt(entity) == null || !eyes.sees(entity)) {
				continue;
			}
			if (idle) {
				// Changing the weapon restarts the cooldown, so only the first tick of a fight loses anything.
				AttackTask.holdWeapon(client, entity);
			}
			Vec3 point = Task.aimAt(entity);
			boolean sweepsOthers = client.player.getMainHandItem().is(ItemTags.SWORDS) && AttackTask.hasBystander(client, entity);
			if (client.player.getAttackStrengthScale(0) >= 1 && !sweepsOthers) {
				if (idle) {
					Task.lookAt(point);
				}
				client.gameMode.attack(client.player, entity);
			}
			return;
		}
	}

	/** Hostile mobs close by with nothing in between, so the model hears of them without having to look. */
	JsonArray threats() {
		JsonArray threats = new JsonArray();
		for (Entity entity : client.level.entitiesForRendering()) {
			if (hostile(entity) && client.player.distanceTo(entity) <= THREAT_RANGE && eyes.sees(entity)) {
				eyes.report(entity.getId());
				JsonObject threat = new JsonObject();
				threat.addProperty("id", entity.getId());
				threat.addProperty("type", BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString());
				threat.addProperty("distance", Math.round(client.player.distanceTo(entity)));
				threats.add(threat);
			}
		}
		return threats;
	}

	/** Mobs that only fight back, and piglins, which may be friendly, are left alone. */
	static boolean hostile(Entity entity) {
		return entity instanceof Enemy && !(entity instanceof NeutralMob) && entity instanceof LivingEntity living
				&& !living.isDeadOrDying()
				&& !BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString().equals("minecraft:piglin");
	}
}
