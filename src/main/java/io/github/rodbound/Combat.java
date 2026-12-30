package io.github.rodbound;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.UseCooldown;

/**
 * Hitting or being hit by another player puts both in combat. While in combat, rods linked to ender pearl
 * stasis chambers can't fire them. Rods linked to redstone machines are unaffected.
 *
 * <p>Those rods carry a vanilla use-cooldown group, so the client draws the usual cooldown sweep over them
 * and won't even try to use them. The server checks again in {@link ChamberLinks#beforeUse} regardless.
 */
public final class Combat {
	public static final Identifier GROUP = Identifier.fromNamespaceAndPath(Rodbound.MOD_ID, "stasis_chamber");
	/** The component a pearl-chamber rod carries. Its own cooldown (one tick) only applies to a successful use. */
	public static final UseCooldown COMPONENT = new UseCooldown(0.05F, Optional.of(GROUP));
	private static final ItemStack PROBE = Util.probe();

	/** The combat end each online player's client was last told about. */
	private static final Map<ServerPlayer, Long> APPLIED = new WeakHashMap<>();

	private Combat() {
	}

	private static final class Util {
		static ItemStack probe() {
			ItemStack stack = new ItemStack(Items.FISHING_ROD);
			stack.set(DataComponents.USE_COOLDOWN, COMPONENT);
			return stack;
		}
	}

	static long now(MinecraftServer server) {
		return server.overworld().getGameTime();
	}

	/** Ticks of combat left for this player, or 0. */
	public static long remaining(MinecraftServer server, UUID player) {
		Long end = RodboundState.get(server).combatEnds.get(player);
		return end == null ? 0 : Math.max(0, end - now(server));
	}

	public static void onDamaged(ServerPlayer victim, DamageSource source) {
		if (source.getEntity() instanceof ServerPlayer attacker && attacker != victim) {
			tag(victim);
			tag(attacker);
		}
	}

	public static void onDeath(ServerPlayer victim, DamageSource source) {
		clear(victim.level().getServer(), victim.getUUID());
		if (source.getEntity() instanceof ServerPlayer attacker && attacker != victim) {
			tag(attacker);
		}
	}

	static void tag(ServerPlayer player) {
		MinecraftServer server = player.level().getServer();
		RodboundState state = RodboundState.get(server);
		if (state.combatTicks() <= 0) {
			return;
		}
		boolean wasInCombat = remaining(server, player.getUUID()) > 0;
		state.combatEnds.put(player.getUUID(), now(server) + state.combatTicks());
		state.setDirty();
		if (!wasInCombat && hasPearlLinks(player)) {
			player.sendOverlayMessage(Component.literal("In combat: your stasis chamber rods are on cooldown for "
					+ format(state.combatTicks())).withStyle(ChatFormatting.RED));
		}
		sync(player);
	}

	public static void clear(MinecraftServer server, UUID player) {
		RodboundState state = RodboundState.get(server);
		if (state.combatEnds.remove(player) != null) {
			state.setDirty();
		}
		ServerPlayer online = server.getPlayerList().getPlayer(player);
		if (online != null) {
			sync(online);
		}
	}

	/** After the cooldown setting changes: nobody stays in combat longer than the new length. */
	static void capTo(MinecraftServer server, int ticks) {
		RodboundState state = RodboundState.get(server);
		long latest = now(server) + ticks;
		state.combatEnds.replaceAll((player, end) -> Math.min(end, latest));
		state.combatEnds.values().removeIf(end -> end <= now(server));
		state.setDirty();
		server.getPlayerList().getPlayers().forEach(Combat::sync);
	}

	public static int inCombatCount(MinecraftServer server) {
		long now = now(server);
		return (int) RodboundState.get(server).combatEnds.values().stream().filter(end -> end > now).count();
	}

	static void tick(MinecraftServer server) {
		if (server.getTickCount() % 20 == 0) {
			server.getPlayerList().getPlayers().forEach(Combat::sync);
		}
	}

	/** Brings the player's rods (tooltips, cooldown group) and their cooldown display up to date. */
	public static void sync(ServerPlayer player) {
		MinecraftServer server = player.level().getServer();
		LinkData data = LinkData.get(server);
		Inventory inventory = player.getInventory();
		for (int i = 0; i < inventory.getContainerSize(); i++) {
			ItemStack stack = inventory.getItem(i);
			java.util.UUID id = stack.is(Items.FISHING_ROD) ? RodTag.get(stack) : null;
			if (id != null) {
				LinkData.Link link = data.ofRod(id);
				if (link == null) {
					// Its chamber was dismantled.
					RodTag.clear(stack);
				} else {
					RodTag.sync(stack, link.kind());
				}
			}
		}

		long left = remaining(server, player.getUUID());
		Long applied = APPLIED.get(player);
		if (left > 0) {
			long end = now(server) + left;
			if (applied == null || applied != end || !player.getCooldowns().isOnCooldown(PROBE)) {
				player.getCooldowns().addCooldown(GROUP, (int) Math.min(left, Integer.MAX_VALUE));
				APPLIED.put(player, end);
			}
		} else {
			if (RodboundState.get(server).combatEnds.remove(player.getUUID()) != null) {
				RodboundState.get(server).setDirty();
			}
			if (applied != null) {
				APPLIED.remove(player);
				player.getCooldowns().removeCooldown(GROUP);
				if (hasPearlLinks(player)) {
					player.sendOverlayMessage(Component.literal("Combat over: your stasis chamber rods are ready").withStyle(ChatFormatting.GREEN));
				}
			}
		}
	}

	private static boolean hasPearlLinks(ServerPlayer player) {
		return LinkData.get(player.level().getServer()).all().stream()
				.anyMatch(link -> link.owner().equals(player.getUUID()) && link.kind().restricted());
	}

	/** 15:00, 1:30:00, 0:05 */
	public static String format(long ticks) {
		long seconds = (ticks + 19) / 20;
		long h = seconds / 3600;
		long m = seconds / 60 % 60;
		long s = seconds % 60;
		return h > 0 ? String.format("%d:%02d:%02d", h, m, s) : String.format("%d:%02d", m, s);
	}
}
