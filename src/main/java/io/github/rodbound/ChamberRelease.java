package io.github.rodbound;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.BasePressurePlateBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Fired chambers whose plate hasn't let go yet. The chamber is usually far away and unloaded, so its
 * chunk is loaded (with the same ticket a flying pearl uses) until the plate has released.
 */
final class ChamberRelease {
	/** Give up after 30 seconds. The link is already gone, so the plate then releases when its chunk next loads. */
	private static final int TIMEOUT_TICKS = 600;
	private static final Map<LinkData.Link, Integer> PENDING = new HashMap<>();

	private ChamberRelease() {
	}

	static void start(LinkData.Link link) {
		PENDING.put(link, TIMEOUT_TICKS);
	}

	static void clear() {
		PENDING.clear();
	}

	static void tick(MinecraftServer server) {
		for (Iterator<Map.Entry<LinkData.Link, Integer>> it = PENDING.entrySet().iterator(); it.hasNext(); ) {
			Map.Entry<LinkData.Link, Integer> entry = it.next();
			ServerLevel level = server.getLevel(entry.getKey().plate().dimension());
			int left = entry.getValue() - 1;
			entry.setValue(left);
			if (level == null || left <= 0 || release(level, entry.getKey(), left)) {
				it.remove();
			}
		}
	}

	/** @return true once the plate has been let go */
	private static boolean release(ServerLevel level, LinkData.Link link, int ticksLeft) {
		BlockPos pos = link.plate().pos();
		ChunkPos chunk = ChunkPos.containing(pos);
		if (!level.isPositionTickingWithEntitiesLoaded(ChunkPos.pack(pos))) {
			// The ticket lasts 40 ticks; renew it every 20.
			if (ticksLeft % 20 == TIMEOUT_TICKS % 20 || ticksLeft == TIMEOUT_TICKS - 1) {
				ServerPlayer.placeEnderPearlTicket(level, chunk);
			}
			return false;
		}
		// Clear every bobber off the plate, whoever it belongs to. Otherwise another player's bobber would keep
		// the plate down, take over the link, and leave this pearl stuck.
		for (FishingHook hook : level.getEntitiesOfClass(FishingHook.class, ChamberLinks.touchBox(pos))) {
			removeBobber(hook);
		}
		BlockState state = level.getBlockState(pos);
		if (state.getBlock() instanceof BasePressurePlateBlock && ChamberLinks.isPowered(state)) {
			state.tick(level, pos, level.getRandom());
		}
		// Keep the chunk ticking a little longer so the pearl reaches the closing trapdoor.
		ServerPlayer.placeEnderPearlTicket(level, chunk);
		return true;
	}

	/** Vanilla empties the owner's bobber slot even if it holds a different, newer bobber. Put that one back. */
	private static void removeBobber(FishingHook hook) {
		Player owner = hook.getPlayerOwner();
		FishingHook current = owner == null ? null : owner.fishing;
		hook.discard();
		if (current != null && current != hook) {
			owner.fishing = current;
		}
	}
}
