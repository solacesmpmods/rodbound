package io.github.rodbound;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.level.ChunkPos;
import org.jspecify.annotations.Nullable;

/** The rules: when a rod becomes linked, how a linked plate behaves, and what each rod does when used. */
public final class ChamberLinks {
	private ChamberLinks() {
	}

	// ---- Plate side ----

	/**
	 * Called each time a wooden plate works out whether it is pressed.
	 *
	 * @return whether a link holds the plate down, regardless of what is standing on it
	 */
	public static boolean checkPlate(ServerLevel level, BlockPos pos, boolean pressed) {
		LinkData data = LinkData.get(level.getServer());
		GlobalPos plate = GlobalPos.of(level.dimension(), pos.immutable());
		LinkData.Link link = data.atPlate(plate);
		// A held plate is always powered, so an unpowered one was replaced (e.g. /setblock) and the link is stale.
		if (link != null && (!isPowered(level.getBlockState(pos)) || trapdoorNearby(level, pos) == Nearby.NO)) {
			data.remove(link);
			link = null;
		}
		if (link != null) {
			link = reclassify(level, data, link);
		}
		if (pressed) {
			link = linkRestingBobber(level, data, plate, link);
		}
		return link != null;
	}

	/**
	 * Pearls usually go in after the bobber has opened the trapdoor, so a redstone-machine link becomes a
	 * pearl-chamber link as soon as a pearl turns up in range. It never goes the other way, so taking the
	 * pearl out can't dodge the combat cooldown.
	 */
	private static LinkData.Link reclassify(ServerLevel level, LinkData data, LinkData.Link link) {
		LinkData.Kind kind = link.kind();
		if (kind == LinkData.Kind.PEARL) {
			return link;
		}
		boolean pearl = pearlNearby(level, link.plate().pos());
		// An offline player's pearls are stored with them, not in the world, so only judge "no pearl" when they're on.
		ServerPlayer owner = level.getServer().getPlayerList().getPlayer(link.owner());
		LinkData.Kind now = pearl ? LinkData.Kind.PEARL : kind == LinkData.Kind.UNKNOWN && owner != null ? LinkData.Kind.REDSTONE : kind;
		if (now == kind) {
			return link;
		}
		LinkData.Link updated = link.withKind(now);
		data.put(updated);
		if (owner != null) {
			Combat.sync(owner);
		}
		return updated;
	}

	/** Any ender pearl within the operator-set distance (16 blocks by default) of the plate, whatever chunk it's in. */
	static boolean pearlNearby(ServerLevel level, BlockPos pos) {
		return pearlNearby(level, pos, RodboundState.get(level.getServer()).pearlRadius());
	}

	/** Straight-line distance from the middle of the plate's block. Only looks at loaded chunks; never loads any. */
	static boolean pearlNearby(ServerLevel level, BlockPos pos, int blocks) {
		Vec3 center = Vec3.atCenterOf(pos);
		double max = (double) blocks * blocks;
		return !level.getEntitiesOfClass(ThrownEnderpearl.class, new AABB(center, center).inflate(blocks),
				pearl -> pearl.isAlive() && pearl.position().distanceToSqr(center) <= max).isEmpty();
	}

	/** Links the rod whose bobber rests on the plate. A player's newer rod takes over from their older one. */
	private static LinkData.@Nullable Link linkRestingBobber(ServerLevel level, LinkData data, GlobalPos plate, LinkData.@Nullable Link current) {
		for (FishingHook hook : level.getEntitiesOfClass(FishingHook.class, touchBox(plate.pos()), FishingHook::onGround)) {
			// Only the bobber the player currently controls counts, not one orphaned by a relog.
			if (!(hook.getPlayerOwner() instanceof ServerPlayer player) || player.fishing != hook) {
				continue;
			}
			UUID hookLink = ((RodHook) hook).rodbound$link();
			if (current != null && (!current.owner().equals(player.getUUID()) || current.rod().equals(Optional.ofNullable(hookLink)))) {
				continue;
			}
			ItemStack rod = findRod(player, hook);
			if (rod == null || trapdoorNearby(level, plate.pos()) != Nearby.YES) {
				continue;
			}
			LinkData.Kind kind = pearlNearby(level, plate.pos()) ? LinkData.Kind.PEARL : LinkData.Kind.REDSTONE;
			LinkData.Link link = new LinkData.Link(plate, player.getUUID(), Optional.of(UUID.randomUUID()), kind);
			data.put(link);
			RodTag.set(rod, link.rod().orElseThrow(), kind);
			((RodHook) hook).rodbound$setLink(link.rod().orElseThrow());
			player.sendOverlayMessage(Component.literal(kind == LinkData.Kind.PEARL
					? "This rod is now linked to this ender pearl stasis chamber"
					: "This rod is now linked to this redstone machine").withStyle(ChatFormatting.AQUA));
			Combat.sync(player);
			return link;
		}
		return current;
	}

	/** Links as soon as the bobber lands, rather than at the plate's next re-check up to a second later. */
	public static void bobberTicked(ServerLevel level, FishingHook hook) {
		if (hook.onGround() && !hook.isRemoved() && ((RodHook) hook).rodbound$link() == null) {
			BlockPos pos = hook.blockPosition();
			BlockState state = level.getBlockState(pos);
			if (isChamberPlate(state) && isPowered(state)) {
				checkPlate(level, pos, true);
			}
		}
	}

	private static @Nullable ItemStack findRod(ServerPlayer player, FishingHook hook) {
		RodHook.Cast cast = ((RodHook) hook).rodbound$cast();
		ItemStack rod = cast == null ? null : cast.find(player);
		UUID id = rod == null ? null : RodTag.get(rod);
		return id != null && LinkData.get(player.level().getServer()).ofRod(id) != null ? null : rod;
	}

	/** A bobber that is holding its chamber open doesn't time out after vanilla's 60 seconds. */
	public static boolean isHolding(ServerLevel level, FishingHook hook) {
		UUID id = ((RodHook) hook).rodbound$link();
		return id != null && LinkData.get(level.getServer()).ofRod(id) != null;
	}

	public static void plateRemoved(ServerLevel level, BlockPos pos) {
		LinkData data = LinkData.get(level.getServer());
		data.remove(data.atPlate(GlobalPos.of(level.dimension(), pos)));
	}

	// ---- Rod side ----

	public enum RodUse {
		/** Carry on with vanilla's cast or reel-in. */
		VANILLA,
		/** The click has been dealt with. */
		HANDLED
	}

	/** Runs before vanilla's rod code on every server-side rod use. */
	public static RodUse beforeUse(ServerLevel level, ServerPlayer player, ItemStack rod) {
		LinkData data = LinkData.get(level.getServer());
		UUID id = RodTag.get(rod);
		LinkData.Link link = id == null ? null : data.ofRod(id);

		if (link != null && !link.owner().equals(player.getUUID())) {
			player.sendOverlayMessage(Component.literal("This rod is linked to someone else's stasis chamber").withStyle(ChatFormatting.RED));
			return RodUse.HANDLED;
		}
		long combat = Combat.remaining(level.getServer(), player.getUUID());
		if (link != null && link.kind().restricted() && combat > 0) {
			player.sendOverlayMessage(Component.literal("In combat: this rod can fire its stasis chamber in " + Combat.format(combat))
					.withStyle(ChatFormatting.RED));
			return RodUse.HANDLED;
		}
		if (link != null) {
			FishingHook hook = player.fishing;
			boolean ownBobber = hook != null && id.equals(((RodHook) hook).rodbound$link());
			data.remove(link);
			RodTag.clear(rod);
			ChamberRelease.start(link);
			if (ownBobber && isInReach(level, hook)) {
				return RodUse.VANILLA;
			}
			if (ownBobber) {
				forget(player, hook);
			}
			reelInFromAfar(level, player, rod);
			return RodUse.HANDLED;
		}

		// The chamber was dismantled since: back to a plain rod.
		RodTag.clear(rod);

		setAsideOtherRodsBobber(level, player, rod);

		List<LinkData.Link> rodless = data.rodless(player.getUUID()).stream()
				.filter(old -> combat <= 0 || !old.kind().restricted()).toList();
		if (!rodless.isEmpty() && player.fishing == null) {
			for (LinkData.Link old : rodless) {
				data.remove(old);
				ChamberRelease.start(old);
			}
			reelInFromAfar(level, player, rod);
			return RodUse.HANDLED;
		}
		return RodUse.VANILLA;
	}

	/**
	 * Vanilla would make this rod reel in whatever bobber the player has out. If that bobber holds a
	 * chamber, or was unloaded, and a different rod cast it, let go of it so this rod can cast normally.
	 * The chamber stays held by its link, not by the bobber.
	 */
	private static void setAsideOtherRodsBobber(ServerLevel level, ServerPlayer player, ItemStack rod) {
		FishingHook hook = player.fishing;
		if (hook == null) {
			return;
		}
		RodHook.Cast cast = ((RodHook) hook).rodbound$cast();
		if ((cast == null || cast.rod() != rod) && (!isInReach(level, hook) || isHolding(level, hook))) {
			forget(player, hook);
		}
	}

	private static boolean isInReach(ServerLevel level, FishingHook hook) {
		return !hook.isRemoved() && hook.level() == level;
	}

	/** A bobber can't look up an owner in another dimension, so discarding it there leaves the player's slot filled. */
	private static void forget(ServerPlayer player, FishingHook hook) {
		hook.discard();
		player.fishing = null;
	}

	/** Vanilla's reel-in feedback, for when the bobber itself is long gone. */
	private static void reelInFromAfar(ServerLevel level, ServerPlayer player, ItemStack rod) {
		level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.FISHING_BOBBER_RETRIEVE,
				SoundSource.NEUTRAL, 1.0F, 0.4F / (level.getRandom().nextFloat() * 0.4F + 0.8F));
		rod.causeUseVibration(player, GameEvent.ITEM_INTERACT_FINISH);
	}

	/** Runs after vanilla's rod code: remembers which rod a fresh bobber came from, and updates fired plates at once. */
	public static void afterUse(ServerLevel level, ServerPlayer player, ItemStack rod) {
		if (player.fishing instanceof RodHook hook && hook.rodbound$cast() == null) {
			hook.rodbound$setCast(RodHook.Cast.of(player, rod));
		}
		ChamberRelease.tick(level.getServer());
	}

	// ---- Shared helpers ----

	/** Plates that can hold a chamber: every wooden plate, and both weighted plates (gold and iron). */
	public static boolean isChamberPlate(BlockState state) {
		return state.is(BlockTags.WOODEN_PRESSURE_PLATES) || state.is(Blocks.LIGHT_WEIGHTED_PRESSURE_PLATE)
				|| state.is(Blocks.HEAVY_WEIGHTED_PRESSURE_PLATE);
	}

	/** Wooden plates are on or off; weighted plates have a 0-15 power level. */
	public static boolean isPowered(BlockState state) {
		return state.getValueOrElse(BlockStateProperties.POWERED, false) || state.getValueOrElse(BlockStateProperties.POWER, 0) > 0;
	}

	/** The box vanilla plates use to detect entities. */
	static AABB touchBox(BlockPos pos) {
		return new AABB(pos.getX() + 0.0625, pos.getY(), pos.getZ() + 0.0625,
				pos.getX() + 0.9375, pos.getY() + 0.25, pos.getZ() + 0.9375);
	}

	private enum Nearby { YES, NO, UNKNOWN }

	/** Whether a trapdoor touches the plate or the block under it (which the plate powers). Never loads chunks. */
	private static Nearby trapdoorNearby(ServerLevel level, BlockPos plate) {
		boolean unknown = false;
		for (BlockPos center : List.of(plate, plate.below())) {
			for (Direction direction : Direction.values()) {
				BlockPos pos = center.relative(direction);
				if (!level.isLoaded(pos)) {
					unknown = true;
				} else if (level.getBlockState(pos).getBlock() instanceof TrapDoorBlock) {
					return Nearby.YES;
				}
			}
		}
		return unknown ? Nearby.UNKNOWN : Nearby.NO;
	}
}
