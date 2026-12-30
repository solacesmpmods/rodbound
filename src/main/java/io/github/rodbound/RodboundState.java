package io.github.rodbound;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/** Operator settings and who is in combat, saved with the world in {@code data/rodbound/state.dat}. */
public final class RodboundState extends SavedData {
	public static final int DEFAULT_PEARL_RADIUS = 16;
	public static final int MIN_PEARL_RADIUS = 1;
	public static final int MAX_PEARL_RADIUS = 128;
	public static final int DEFAULT_COMBAT_TICKS = 15 * 60 * 20;

	static final Codec<RodboundState> CODEC = RecordCodecBuilder.create(i -> i.group(
			// Blocks. 1.1.0 saved a chunk radius under "pearl_check_radius"; that is ignored.
			Codec.intRange(MIN_PEARL_RADIUS, MAX_PEARL_RADIUS).optionalFieldOf("pearl_check_blocks", DEFAULT_PEARL_RADIUS).forGetter(s -> s.pearlRadius),
			Codec.intRange(0, Integer.MAX_VALUE).optionalFieldOf("combat_cooldown_ticks", DEFAULT_COMBAT_TICKS).forGetter(s -> s.combatTicks),
			Codec.unboundedMap(UUIDUtil.STRING_CODEC, Codec.LONG).optionalFieldOf("combat_ends", Map.of()).forGetter(s -> s.combatEnds)
	).apply(i, RodboundState::new));

	static final SavedDataType<RodboundState> TYPE = new SavedDataType<>(
			Identifier.fromNamespaceAndPath(Rodbound.MOD_ID, "state"), RodboundState::new, CODEC, null);

	private int pearlRadius;
	private int combatTicks;
	/** Game time (overworld) at which each player's combat ends. */
	final Map<UUID, Long> combatEnds = new HashMap<>();

	public RodboundState() {
		this(DEFAULT_PEARL_RADIUS, DEFAULT_COMBAT_TICKS, Map.of());
	}

	private RodboundState(int pearlRadius, int combatTicks, Map<UUID, Long> combatEnds) {
		this.pearlRadius = pearlRadius;
		this.combatTicks = combatTicks;
		this.combatEnds.putAll(combatEnds);
	}

	public static RodboundState get(MinecraftServer server) {
		return server.getDataStorage().computeIfAbsent(TYPE);
	}

	public int pearlRadius() {
		return pearlRadius;
	}

	public void setPearlRadius(int radius) {
		pearlRadius = radius;
		setDirty();
	}

	public int combatTicks() {
		return combatTicks;
	}

	public void setCombatTicks(int ticks) {
		combatTicks = ticks;
		setDirty();
	}
}
