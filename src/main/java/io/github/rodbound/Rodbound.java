package io.github.rodbound;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.level.ServerPlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Rodbound: each fishing rod remembers the stasis chamber its own bobber is holding open.
 *
 * <p>Vanilla keeps one bobber slot per <em>player</em>, so whichever rod is used next reels in the
 * bobber on the stasis plate. Here the link belongs to the rod item instead. See {@link ChamberLinks}
 * for the rules and {@link LinkData} for what is saved.
 */
public final class Rodbound implements ModInitializer {
	public static final String MOD_ID = "rodbound";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		ServerLifecycleEvents.SERVER_STARTED.register(server -> LinkData.get(server).importStasisLatch(server));
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> ChamberRelease.clear());
		ServerTickEvents.END_SERVER_TICK.register(ChamberRelease::tick);
		ServerTickEvents.END_SERVER_TICK.register(Combat::tick);
		ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
			if (entity instanceof ServerPlayer victim) {
				Combat.onDamaged(victim, source);
			}
		});
		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			if (entity instanceof ServerPlayer victim) {
				Combat.onDeath(victim, source);
			}
		});
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> Combat.sync(handler.player));
		CommandRegistrationCallback.EVENT.register((dispatcher, registries, environment) -> RodboundCommand.register(dispatcher));
	}
}
