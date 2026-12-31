package minecraftmcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.AbstractBannerBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.PowderSnowBlock;
import net.minecraft.world.level.block.TintedGlassBlock;
import net.minecraft.world.level.block.TransparentBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * What the model knows about the world. Everything comes from lines of sight starting at the player's eyes:
 * nothing may read a block that no such line reached. Client thread only.
 *
 * NOTE(simplified): a grid of rays, so a thin or distant block can slip between two of them. More rays or
 * looking again from closer up finds it.
 */
final class Eyes {
	private static final int MAX_RANGE = 48;
	private static final int MAX_MEMORY = 100_000;
	private static final int POSITIONS_PER_BLOCK = 8;

	record Seen(String id, long nanos) {
	}

	private final Minecraft client;
	/** Insertion order is the order of last sighting, so the oldest is forgotten first. */
	private final Map<BlockPos, Seen> memory = new LinkedHashMap<>();
	private ClientLevel rememberedLevel;
	/** Ids of the creatures and items look has reported. */
	private final Set<Integer> reported = new HashSet<>();
	/** Refreshed at the start of each look. */
	private final List<AABB> paintings = new ArrayList<>();

	Eyes(Minecraft client) {
		this.client = client;
	}

	private static final class View {
		final Map<BlockPos, String> blocks = new LinkedHashMap<>();
		int dark;
	}

	/** Which way the eyes point, and how wide they see (as tangents of half the angle). */
	private record Frame(Vec3 forward, Vec3 right, Vec3 up, double width, double height) {
		static Frame of(float pitch, float yaw, double width, double height) {
			Vec3 forward = Entity.calculateViewVector(pitch, yaw);
			Vec3 right = Entity.calculateViewVector(0, yaw + 90);
			return new Frame(forward, right, right.cross(forward), width, height);
		}

		Vec3 ray(double x, double y) {
			return forward.add(right.scale(x * width)).add(up.scale(y * height)).normalize();
		}

		boolean contains(Vec3 offset) {
			double depth = offset.dot(forward);
			return depth > 0 && Math.abs(offset.dot(right)) <= depth * width && Math.abs(offset.dot(up)) <= depth * height;
		}
	}

	/** Forgets blocks that have left memory's world. Safe to call without a world. */
	void forgetOtherWorlds() {
		if (client.level != rememberedLevel) {
			memory.clear();
			reported.clear();
			rememberedLevel = client.level;
		}
	}

	/** @param direction null for the way the player faces, a compass point, up, down or around */
	JsonObject look(String direction) {
		forgetOtherWorlds();
		LocalPlayer player = client.player;
		View view = new View();
		paintings.clear();
		for (Entity entity : client.level.entitiesForRendering()) {
			// Block rays pass through entities, and a painting covers as much as a wall.
			if (BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString().equals("minecraft:painting")) {
				paintings.add(entity.getBoundingBox());
			}
		}
		List<Frame> frames = frames(direction);
		for (Frame frame : frames) {
			cast(frame, view);
		}

		JsonObject reply = new JsonObject();
		reply.add("position", json(player.blockPosition()));
		reply.addProperty("facing", direction != null ? direction : player.getDirection().getName().toLowerCase(Locale.ROOT));
		reply.add("blocks", blocks(view.blocks));
		reply.addProperty("dark_rays", view.dark);
		reply.add("entities", entities(frames));
		return reply;
	}

	/** Only from memory, never from the world itself. */
	JsonObject find(String name) {
		forgetOtherWorlds();
		BlockPos eyes = BlockPos.containing(client.player.getEyePosition());
		JsonArray found = new JsonArray();
		memory.entrySet().stream()
				.filter(entry -> entry.getValue().id().contains(name.toLowerCase(Locale.ROOT)))
				.sorted(Comparator.comparingDouble(entry -> entry.getKey().distSqr(eyes)))
				.limit(16)
				.forEach(entry -> {
					JsonObject block = new JsonObject();
					block.addProperty("block", entry.getValue().id());
					block.add("position", json(entry.getKey()));
					block.addProperty("seen_seconds_ago", (System.nanoTime() - entry.getValue().nanos()) / 1_000_000_000);
					found.add(block);
				});
		JsonObject reply = new JsonObject();
		reply.add("found", found);
		return reply;
	}

	/** Whether the model has seen this block and it was still there the last time. */
	boolean remembers(BlockPos pos) {
		forgetOtherWorlds();
		return memory.containsKey(pos);
	}

	/** For a block the player has just put there. */
	void remember(BlockPos pos) {
		forgetOtherWorlds();
		BlockPos at = pos.immutable();
		memory.remove(at);
		memory.put(at, new Seen(BuiltInRegistries.BLOCK.getKey(client.level.getBlockState(at).getBlock()).toString(), System.nanoTime()));
	}

	/** Whether the player could see this creature or item by turning towards it: nothing in between, and lit. */
	boolean sees(Entity entity) {
		LocalPlayer player = client.player;
		if (!inSight(entity)) {
			return false;
		}
		ClientLevel level = (ClientLevel) player.level();
		Vec3 eyes = player.getEyePosition();
		return !entity.isInvisible() && (clearLine(level, eyes, entity.getEyePosition())
				|| clearLine(level, eyes, entity.getBoundingBox().getCenter()))
				&& (level.getMaxLocalRawBrightness(entity.blockPosition()) > 0 || player.hasEffect(MobEffects.NIGHT_VISION));
	}

	/** Counts a creature as named to the model, which may then be attacked or used by id. */
	void report(int id) {
		forgetOtherWorlds();
		reported.add(id);
	}

	/** Whether look has ever named this creature. */
	boolean hasReported(int id) {
		forgetOtherWorlds();
		return reported.contains(id);
	}

	/** The nearest remembered block of this kind, or null. */
	BlockPos nearestRemembered(String id) {
		forgetOtherWorlds();
		BlockPos eyes = BlockPos.containing(client.player.getEyePosition());
		return memory.entrySet().stream().filter(entry -> entry.getValue().id().equals(id)).map(Map.Entry::getKey)
				.min(Comparator.comparingDouble(pos -> pos.distSqr(eyes))).orElse(null);
	}

	private List<Frame> frames(String direction) {
		if ("around".equals(direction)) {
			// Six square views, one per face of a cube, cover every direction.
			List<Frame> all = new ArrayList<>();
			for (float yaw : new float[] {0, 90, 180, 270}) {
				all.add(Frame.of(0, yaw, 1, 1));
			}
			all.add(Frame.of(90, 0, 1, 1));
			all.add(Frame.of(-90, 0, 1, 1));
			return all;
		}
		float pitch = client.player.getXRot();
		float yaw = client.player.getYRot();
		if (direction != null) {
			pitch = direction.equals("up") ? -90 : direction.equals("down") ? 90 : 0;
			yaw = switch (direction) {
				case "south" -> 0;
				case "west" -> 90;
				case "north" -> 180;
				case "east" -> 270;
				default -> yaw;
			};
		}
		double height = Math.tan(Math.toRadians(client.options.fov().get()) / 2);
		double width = height * client.getWindow().getWidth() / client.getWindow().getHeight();
		return List.of(Frame.of(pitch, yaw, width, height));
	}

	private int range() {
		if (blinded()) {
			return 5;
		}
		return Math.min(MAX_RANGE, client.options.renderDistance().get() * 16);
	}

	/** Creatures show as far as the game draws them for the player, which is well beyond where blocks are read. */
	private boolean inSight(Entity entity) {
		double distance = client.player.distanceToSqr(entity);
		int chunks = client.options.renderDistance().get();
		double limit = blinded() ? 5 : chunks * 16;
		return distance <= limit * limit && entity.shouldRenderAtSqrDistance(distance);
	}

	private boolean blinded() {
		return client.player.hasEffect(MobEffects.BLINDNESS) || client.player.hasEffect(MobEffects.DARKNESS);
	}

	private void cast(Frame frame, View view) {
		Vec3 eyes = client.player.getEyePosition();
		int range = range();
		int columns = 128;
		int rows = Math.max(16, (int) (columns * frame.height() / frame.width()));
		for (int column = 0; column < columns; column++) {
			for (int row = 0; row < rows; row++) {
				Vec3 end = eyes.add(frame.ray((column + 0.5) / columns * 2 - 1, (row + 0.5) / rows * 2 - 1).scale(range));
				BlockGetter.traverseBlocks(eyes, end, view, (seeing, pos) -> pass(eyes, end, pos, seeing), seeing -> Boolean.TRUE);
			}
		}
	}

	/** Follows one ray into one block. Returns null if the ray goes on. */
	private Boolean pass(Vec3 eyes, Vec3 end, BlockPos pos, View view) {
		ClientLevel level = client.level;
		if (!level.hasChunkAt(pos)) {
			return true;
		}
		BlockState state = level.getBlockState(pos);
		if (state.isAir()) {
			// In the dark an empty space looks like anything else, so what was there stays remembered.
			if (memory.containsKey(pos) && lit(pos)) {
				memory.remove(pos);
			}
			return null;
		}
		if (state.getBlock() instanceof LiquidBlock) {
			boolean water = state.getFluidState().getType().isSame(Fluids.WATER);
			see(pos, state, pos.relative(Direction.UP), view);
			return water ? null : true;
		}
		BlockHitResult hit = state.getShape(level, pos).clip(eyes, end, pos);
		if (hit == null) {
			return null;
		}
		if (behindPainting(eyes, hit.getLocation())) {
			return true;
		}
		see(pos, state, pos.relative(hit.getDirection()), view);
		return blocksSight(level, state, pos) ? true : null;
	}

	/**
	 * For a block the line has touched. Only glass, bars and things that can be walked through let it pass: the game's
	 * own "occludes" flag is also off for doors, shulker boxes and others that hide what is behind them.
	 */
	private static boolean blocksSight(ClientLevel level, BlockState state, BlockPos pos) {
		Block block = state.getBlock();
		if (block instanceof TransparentBlock && !(block instanceof TintedGlassBlock) || block instanceof IronBarsBlock) {
			return false;
		}
		// These can be walked through, at least in part, and still hide things.
		if (block instanceof PowderSnowBlock || block instanceof SnowLayerBlock || block instanceof AbstractBannerBlock
				|| block instanceof SignBlock) {
			return true;
		}
		return !state.getCollisionShape(level, pos).isEmpty();
	}

	/** Whether nothing that hides things lies between the two points. */
	static boolean clearLine(ClientLevel level, Vec3 from, Vec3 to) {
		return BlockGetter.traverseBlocks(from, to, level, (world, pos) -> {
			BlockState state = world.getBlockState(pos);
			if (state.isAir()) {
				return null;
			}
			if (state.getBlock() instanceof LiquidBlock) {
				return state.getFluidState().getType().isSame(Fluids.WATER) ? null : false;
			}
			return state.getShape(world, pos).clip(from, to, pos) != null && blocksSight(world, state, pos) ? false : null;
		}, world -> true);
	}

	private boolean behindPainting(Vec3 from, Vec3 to) {
		return paintings.stream().anyMatch(box -> box.clip(from, to).isPresent());
	}

	private boolean lit(BlockPos space) {
		return client.level.getMaxLocalRawBrightness(space) > 0 || client.player.hasEffect(MobEffects.NIGHT_VISION);
	}

	/** A block shows if light reaches the space in front of it. */
	private void see(BlockPos pos, BlockState state, BlockPos front, View view) {
		if (state.getLightEmission() == 0 && !lit(front)) {
			view.dark++;
			return;
		}
		BlockPos at = pos.immutable();
		String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
		view.blocks.put(at, id);
		memory.remove(at);
		memory.put(at, new Seen(id, System.nanoTime()));
		if (memory.size() > MAX_MEMORY) {
			memory.remove(memory.keySet().iterator().next());
		}
	}

	/** Grouped by kind, nearest first, with the nearest positions of each. */
	private JsonObject blocks(Map<BlockPos, String> seen) {
		BlockPos eyes = BlockPos.containing(client.player.getEyePosition());
		Map<String, List<BlockPos>> byId = new LinkedHashMap<>();
		seen.entrySet().stream().sorted(Comparator.comparingDouble(entry -> entry.getKey().distSqr(eyes)))
				.forEach(entry -> byId.computeIfAbsent(entry.getValue(), id -> new ArrayList<>()).add(entry.getKey()));
		JsonObject blocks = new JsonObject();
		byId.forEach((id, positions) -> {
			JsonObject kind = new JsonObject();
			kind.addProperty("count", positions.size());
			JsonArray nearest = new JsonArray();
			positions.stream().limit(POSITIONS_PER_BLOCK).forEach(pos -> nearest.add(json(pos)));
			kind.add("nearest", nearest);
			blocks.add(id, kind);
		});
		return blocks;
	}

	private JsonArray entities(List<Frame> frames) {
		LocalPlayer player = client.player;
		Vec3 eyes = player.getEyePosition();
		List<Entity> visible = new ArrayList<>();
		for (Entity entity : client.level.entitiesForRendering()) {
			Vec3 offset = entity.getBoundingBox().getCenter().subtract(eyes);
			if (entity == player || !inSight(entity) || entity.isInvisible()
					|| frames.stream().noneMatch(frame -> frame.contains(offset))
					|| !clearLine(client.level, eyes, entity.getEyePosition())
							&& !clearLine(client.level, eyes, entity.getBoundingBox().getCenter())
					|| !paintings.contains(entity.getBoundingBox()) && behindPainting(eyes, entity.getBoundingBox().getCenter())) {
				continue;
			}
			if (lit(entity.blockPosition())) {
				visible.add(entity);
			}
		}
		// Creatures before dropped items and the like, so that a pile of drops does not hide a villager.
		visible.sort(Comparator.<Entity, Boolean>comparing(entity -> !(entity instanceof LivingEntity))
				.thenComparingDouble(player::distanceTo));
		JsonArray entities = new JsonArray();
		visible.stream().limit(40).forEach(entity -> {
			JsonObject seen = new JsonObject();
			reported.add(entity.getId());
			seen.addProperty("id", entity.getId());
			seen.addProperty("type", BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString());
			seen.add("position", json(entity.blockPosition()));
			seen.addProperty("distance", Math.round(player.distanceTo(entity)));
			if (entity instanceof ItemEntity item) {
				seen.addProperty("item", BuiltInRegistries.ITEM.getKey(item.getItem().getItem()).toString());
			}
			if (entity.hasCustomName()) {
				seen.addProperty("name_untrusted", entity.getCustomName().getString());
			}
			entities.add(seen);
		});
		return entities;
	}

	private static JsonArray json(BlockPos pos) {
		JsonArray position = new JsonArray();
		position.add(pos.getX());
		position.add(pos.getY());
		position.add(pos.getZ());
		return position;
	}
}
