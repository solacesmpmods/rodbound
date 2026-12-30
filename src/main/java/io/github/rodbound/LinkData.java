package io.github.rodbound;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.jspecify.annotations.Nullable;

/**
 * Every linked chamber, saved with the world in {@code data/rodbound/links.dat}. The rod item carries
 * only its random link id; where that id leads lives here, so items never reveal a chamber's location.
 */
public final class LinkData extends SavedData {
	/**
	 * @param plate the held pressure plate
	 * @param owner the player whose bobber set the chamber
	 * @param rod   the linked rod's id; empty only for chambers imported from Stasis Latch, which any of
	 *              the owner's unlinked rods can fire
	 */
	public record Link(GlobalPos plate, UUID owner, Optional<UUID> rod, Kind kind) {
		static final Codec<Link> CODEC = RecordCodecBuilder.create(i -> i.group(
				GlobalPos.MAP_CODEC.forGetter(Link::plate),
				UUIDUtil.CODEC.fieldOf("owner").forGetter(Link::owner),
				UUIDUtil.CODEC.optionalFieldOf("rod").forGetter(Link::rod),
				Kind.CODEC.optionalFieldOf("kind", Kind.UNKNOWN).forGetter(Link::kind)
		).apply(i, Link::new));

		public Link withKind(Kind kind) {
			return new Link(plate, owner, rod, kind);
		}
	}

	/** What the plate holds open, decided by whether an ender pearl was found nearby. */
	public enum Kind {
		PEARL("Linked to an ender pearl stasis chamber"),
		REDSTONE("Linked to a redstone machine"),
		/** Set before this was tracked (1.0.x, Stasis Latch). Decided the next time the chamber is checked with its owner online. */
		UNKNOWN("Linked to a stasis chamber");

		static final Codec<Kind> CODEC = Codec.STRING.xmap(
				name -> java.util.Arrays.stream(values()).filter(k -> k.name().equalsIgnoreCase(name)).findFirst().orElse(UNKNOWN),
				kind -> kind.name().toLowerCase(java.util.Locale.ROOT));

		public final String tooltip;

		Kind(String tooltip) {
			this.tooltip = tooltip;
		}

		/** Whether combat blocks firing. Unclassified chambers count as pearl chambers until checked. */
		public boolean restricted() {
			return this != REDSTONE;
		}
	}

	static final Codec<LinkData> CODEC = RecordCodecBuilder.create(i -> i.group(
			Link.CODEC.listOf().fieldOf("links").forGetter(LinkData::all),
			Codec.BOOL.optionalFieldOf("imported_stasis_latch", false).forGetter(d -> d.importedStasisLatch)
	).apply(i, LinkData::new));

	// Fabric API allows a null DataFixTypes for modded saved data.
	static final SavedDataType<LinkData> TYPE = new SavedDataType<>(
			Identifier.fromNamespaceAndPath(Rodbound.MOD_ID, "links"), LinkData::new, CODEC, null);

	private final Map<GlobalPos, Link> byPlate = new HashMap<>();
	private final Map<UUID, Link> byRod = new HashMap<>();
	private boolean importedStasisLatch;

	public LinkData() {
	}

	private LinkData(List<Link> links, boolean importedStasisLatch) {
		links.forEach(this::put);
		this.importedStasisLatch = importedStasisLatch;
	}

	public static LinkData get(MinecraftServer server) {
		return server.getDataStorage().computeIfAbsent(TYPE);
	}

	public List<Link> all() {
		return List.copyOf(byPlate.values());
	}

	public @Nullable Link atPlate(GlobalPos plate) {
		return byPlate.get(plate);
	}

	public @Nullable Link ofRod(UUID rod) {
		return byRod.get(rod);
	}

	/** Chambers of this player that came from Stasis Latch and so have no particular rod. */
	public List<Link> rodless(UUID owner) {
		return byPlate.values().stream().filter(l -> l.rod().isEmpty() && l.owner().equals(owner)).toList();
	}

	/** Adds a link, replacing whatever the plate or the rod was linked to before. */
	public void put(Link link) {
		remove(byPlate.get(link.plate()));
		link.rod().ifPresent(rod -> remove(byRod.get(rod)));
		byPlate.put(link.plate(), link);
		link.rod().ifPresent(rod -> byRod.put(rod, link));
		setDirty();
	}

	public void remove(@Nullable Link link) {
		if (link != null && byPlate.remove(link.plate(), link)) {
			link.rod().ifPresent(byRod::remove);
			setDirty();
		}
	}

	/** One-time copy of chambers already set with the Stasis Latch mod. Its own file is left untouched. */
	void importStasisLatch(MinecraftServer server) {
		if (importedStasisLatch) {
			return;
		}
		importedStasisLatch = true;
		setDirty();
		StasisLatchFile old = server.getDataStorage().get(StasisLatchFile.TYPE);
		if (old == null) {
			return;
		}
		int count = 0;
		for (Link link : old.links) {
			if (!byPlate.containsKey(link.plate())) {
				put(new Link(link.plate(), link.owner(), Optional.empty(), Kind.UNKNOWN));
				count++;
			}
		}
		Rodbound.LOGGER.info("Imported {} chamber(s) set with Stasis Latch", count);
	}

	/** Reads Stasis Latch's {@code data/stasislatch/latches.dat}: the same fields as a link, minus the rod. */
	static final class StasisLatchFile extends SavedData {
		static final SavedDataType<StasisLatchFile> TYPE = new SavedDataType<>(
				Identifier.fromNamespaceAndPath("stasislatch", "latches"),
				() -> new StasisLatchFile(List.of()),
				Link.CODEC.listOf().fieldOf("latches").codec().xmap(StasisLatchFile::new, f -> f.links),
				null);

		final List<Link> links;

		StasisLatchFile(List<Link> links) {
			this.links = new ArrayList<>(links);
		}
	}
}
