package io.github.rodbound;

import com.mojang.serialization.Codec;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.SavedDataStorage;

public class RodboundGameTest {
	/** Player with three plain rods in slots 0-2, a chamber holding their pearl, and rod 0's bobber resting on the plate. */
	static final class Setup {
		private static final java.util.Map<GameTestHelper, Setup> ACTIVE = new java.util.IdentityHashMap<>();

		static void finish(GameTestHelper h) {
			Setup setup = ACTIVE.remove(h);
			if (setup != null) {
				setup.server.getPlayerList().remove(setup.player);
			}
		}

		final GameTestHelper h;
		final MinecraftServer server;
		final Chamber chamber;
		ServerPlayer player;
		FishingHook hook;

		Setup(GameTestHelper h) {
			this.h = h;
			this.server = h.getLevel().getServer();
			ACTIVE.put(h, this);
			h.getLevel().getGameRules().set(net.minecraft.world.level.gamerules.GameRules.SPAWN_MOBS, false, server);
			// The test server starts with distances of 0, so nothing near a player would tick.
			server.getPlayerList().setViewDistance(6);
			server.getPlayerList().setSimulationDistance(5);
			this.player = Chamber.join(h.getLevel());
			this.chamber = new Chamber(h.getLevel(), Chamber.site());
			chamber.visit(player);
		}

		ItemStack rod(int slot) {
			return player.getInventory().getItem(slot);
		}

		ServerLevel nether() {
			return server.getLevel(Level.NETHER);
		}

		void check(boolean ok, String what) {
			h.assertTrue(ok, ok ? what : what + chamber.describe());
		}

		void goToNether() {
			Chamber.teleport(player, nether(), chamber.base.getX(), 100, chamber.base.getZ());
		}

		/** Waits for chunks, sets the chamber with rod 0, and confirms the link. */
		Steps set() {
			return new Steps(h)
					.thenWaitUntil(() -> check(h.getLevel().isPositionTickingWithEntitiesLoaded(ChunkPos.pack(chamber.base)), "chunk ticking"))
					.thenIdle(30)
					.thenExecute(() -> hook = chamber.castOntoPlate(player, 0))
					.thenIdle(25)
					.thenExecute(() -> chamber.throwPearl(player))
					.thenIdle(100)
					.thenExecute(() -> {
						check(chamber.held(), "bobber holds the trapdoor open");
						check(chamber.link() != null, "chamber is linked");
						check(chamber.link().rod().orElseThrow().equals(RodTag.get(rod(0))), "rod 0 carries the link");
						check(chamber.link().kind() == LinkData.Kind.PEARL, "pearl thrown after casting makes it a pearl chamber");
						check(rod(0).get(DataComponents.LORE).lines().contains(RodTag.line(LinkData.Kind.PEARL)), "rod 0 shows the pearl chamber tooltip");
						check(RodTag.get(rod(1)) == null && RodTag.get(rod(2)) == null, "identical rods are not linked");
						check(chamber.pearl.isAlive(), "pearl is in stasis");
					});
		}

		void assertStillSet(String when) {
			check(chamber.held(), "still held " + when);
			check(chamber.link() != null, "still linked " + when);
			check(!chamber.playerIsHere(player) || !chamber.pearl.isRemoved(), "pearl has not fired " + when);
		}

		void assertFired() {
			check(!chamber.held(), "plate let go and trapdoor closed");
			check(chamber.playerIsHere(player), "player was teleported to the pearl");
			check(chamber.link() == null, "link is gone");
		}
	}

	@GameTest(maxTicks = 600)
	public void otherRodsFishNormallyWhileChamberHolds(GameTestHelper h) {
		Setup s = new Setup(h);
		s.set().thenExecute(() -> {
			Chamber.use(s.player, 1);
			s.check(s.player.fishing != null && s.player.fishing != s.hook && s.player.fishing.isAlive(), "rod 1 cast its own bobber on the first click");
			s.check(s.hook.isRemoved(), "rod 0's bobber was set aside");
		}).thenIdle(60).thenExecute(() -> {
			s.assertStillSet("after casting rod 1");
			Chamber.use(s.player, 1);
			s.check(s.player.fishing == null, "rod 1 reeled in");
		}).thenIdle(60).thenExecute(() -> {
			s.assertStillSet("after reeling rod 1");
			Chamber.teleport(s.player, h.getLevel(), s.chamber.base.getX() + 300, 100, s.chamber.base.getZ());
			Chamber.use(s.player, 2);
			FishingHook other = s.player.fishing;
			Chamber.use(s.player, 0);
			s.check(other.isAlive() && s.player.fishing == other, "firing with rod 0 leaves rod 2's bobber out");
		}).thenIdle(20).thenExecute(() -> {
			s.assertFired();
			s.check(ItemStack.matches(s.rod(0), new ItemStack(Items.FISHING_ROD)), "rod 0 is a plain rod again");
		}).thenSucceed();
	}

	@GameTest(maxTicks = 800)
	public void firesFromTheNetherWithOnlyTheLinkedRod(GameTestHelper h) {
		Setup s = new Setup(h);
		s.set().thenExecute(s::goToNether).thenIdle(100).thenExecute(() -> {
			s.assertStillSet("from the Nether");
			Chamber.use(s.player, 1);
			s.check(s.player.fishing != null && s.player.fishing.level() == s.nether(), "rod 1 casts in the Nether on the first click");
			Chamber.use(s.player, 1);
		}).thenIdle(60).thenExecute(() -> {
			s.assertStillSet("after using rod 1 in the Nether");
			s.check(s.player.level() == s.nether(), "player is still in the Nether");
			Chamber.use(s.player, 0);
		}).thenIdle(20).thenExecute(s::assertFired).thenExecute(() -> {
			Chamber.use(s.player, 0);
			s.check(s.player.fishing != null && s.player.fishing.isAlive(), "rod 0 casts normally afterwards");
		}).thenSucceed();
	}

	@GameTest(maxTicks = 800)
	public void firesFromTheNetherStraightAway(GameTestHelper h) {
		Setup s = new Setup(h);
		s.set().thenExecute(() -> {
			s.goToNether();
			Chamber.use(s.player, 0);
			s.check(s.player.fishing == null, "no stuck bobber");
		}).thenIdle(30).thenExecute(s::assertFired).thenSucceed();
	}

	@GameTest(maxTicks = 800)
	public void twoChambersTwoRods(GameTestHelper h) {
		Setup s = new Setup(h);
		Chamber second = new Chamber(h.getLevel(), s.chamber.base.offset(0, 0, 10));
		s.set().thenExecute(() -> second.castOntoPlate(s.player, 1)).thenIdle(25)
				.thenExecute(() -> second.throwPearl(s.player)).thenIdle(40).thenExecute(() -> {
			s.check(s.chamber.held() && second.held(), "both chambers are set");
			s.check(!RodTag.get(s.rod(0)).equals(RodTag.get(s.rod(1))), "different links");
			s.goToNether();
		}).thenIdle(60).thenExecute(() -> Chamber.use(s.player, 1)).thenIdle(20).thenExecute(() -> {
			s.check(second.playerIsHere(s.player) && !second.held(), "rod 1 fired the second chamber");
			s.assertStillSet("after firing the other chamber");
			s.goToNether();
		}).thenIdle(40).thenExecute(() -> Chamber.use(s.player, 0)).thenIdle(20).thenExecute(s::assertFired).thenSucceed();
	}

	@GameTest(maxTicks = 3000)
	public void survivesLogoutUnloadAndRelogin(GameTestHelper h) {
		Setup s = new Setup(h);
		long chunk = ChunkPos.pack(s.chamber.base);
		s.set().thenExecute(() -> s.server.getPlayerList().remove(s.player))
				.thenWaitUntil(() -> h.assertTrue(!h.getLevel().isLoaded(s.chamber.base), "chamber chunk unloaded"))
				.thenIdle(40)
				.thenExecute(() -> {
					s.check(s.chamber.link() != null, "link remains while unloaded");
					h.getLevel().getChunkSource().addTicketWithRadius(net.minecraft.server.level.TicketType.ENDER_PEARL, ChunkPos.containing(s.chamber.base), 2);
				})
				.thenWaitUntil(() -> s.check(h.getLevel().isPositionTickingWithEntitiesLoaded(chunk), "reloaded by someone else"))
				.thenIdle(30).thenExecute(() -> s.check(s.chamber.held(), "held after reload"))
				.thenExecute(() -> {
					s.player = Chamber.join(h.getLevel(), s.player.getGameProfile(), true);
					s.check(s.player.getEnderPearls().size() == 1, "pearl came back with its owner");
					Chamber.teleport(s.player, h.getLevel(), s.chamber.base.getX() + 400, 100, s.chamber.base.getZ());
				}).thenIdle(60).thenExecute(() -> {
					s.check(s.chamber.held(), "held after relogin");
					Chamber.use(s.player, 1);
				}).thenIdle(40).thenExecute(() -> {
					s.check(s.chamber.held() && !s.chamber.playerIsHere(s.player), "rod 1 doesn't fire after relogin");
					Chamber.use(s.player, 0);
				}).thenIdle(20).thenExecute(s::assertFired).thenSucceed();
	}

	/** No pearl, so nothing but the mod's own ticket can load the chamber. */
	@GameTest(maxTicks = 3000)
	public void releasesAPlateInAnUnloadedChunk(GameTestHelper h) {
		Setup s = new Setup(h);
		s.set().thenExecute(() -> {
			s.chamber.pearl.discard();
			s.goToNether();
		}).thenWaitUntil(() -> h.assertTrue(!h.getLevel().isLoaded(s.chamber.base), "chamber chunk unloaded"))
				.thenExecute(() -> Chamber.use(s.player, 0))
				.thenWaitUntil(() -> s.check(h.getLevel().isLoaded(s.chamber.base) && !s.chamber.held(), "released remotely"))
				.thenSucceed();
	}

	@GameTest(maxTicks = 600)
	public void dismantlingClearsTheLink(GameTestHelper h) {
		Setup s = new Setup(h);
		Chamber second = new Chamber(h.getLevel(), s.chamber.base.offset(0, 0, 10));
		s.set().thenExecute(() -> second.castOntoPlate(s.player, 1)).thenIdle(25).thenExecute(() -> {
			s.check(second.link() != null, "second chamber linked");
			h.getLevel().destroyBlock(s.chamber.plate(), false);
			h.getLevel().destroyBlock(second.trapdoor(), false);
			s.check(s.chamber.link() == null, "breaking the plate clears the link");
		}).thenIdle(45).thenExecute(() -> {
			s.check(second.link() == null, "breaking the trapdoor clears the link");
			Chamber.use(s.player, 1);
			s.check(s.player.fishing == null, "rod 1 reels in its own bobber");
			Chamber.use(s.player, 0);
			s.check(s.player.fishing != null && s.player.fishing.isAlive(), "rod 0 casts on the first click");
			s.check(ItemStack.matches(s.rod(0), new ItemStack(Items.FISHING_ROD)), "rod 0 is plain again");
		}).thenSucceed();
	}

	@GameTest(maxTicks = 600)
	public void replacedPlateIsNotStuck(GameTestHelper h) {
		Setup s = new Setup(h);
		s.set().thenExecute(() -> s.player.getInventory().setSelectedSlot(8)).thenIdle(5).thenExecute(() -> {
			h.getLevel().setBlock(s.chamber.plate(), Blocks.OAK_PRESSURE_PLATE.defaultBlockState(), Block.UPDATE_CLIENTS);
			// Something other than a bobber steps on it and off again.
			var item = h.getLevel().addFreshEntity(new net.minecraft.world.entity.item.ItemEntity(h.getLevel(),
					s.chamber.plate().getX() + 0.5, s.chamber.plate().getY() + 0.1, s.chamber.plate().getZ() + 0.5, new ItemStack(Items.STICK), 0, 0, 0));
		}).thenIdle(10).thenExecute(() -> {
			s.check(s.chamber.link() == null, "stale link dropped");
			h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, ChamberLinks.touchBox(s.chamber.plate())).forEach(net.minecraft.world.entity.Entity::discard);
		}).thenIdle(45).thenExecute(() -> s.check(!s.chamber.held(), "plate releases")).thenSucceed();
	}

	@GameTest(maxTicks = 600)
	public void someoneElseCannotFireIt(GameTestHelper h) {
		Setup s = new Setup(h);
		ServerPlayer thief = Chamber.join(h.getLevel());
		s.chamber.visit(thief);
		s.set().thenExecute(() -> {
			Chamber.use(thief, 0);
			Chamber.use(thief, 0);
			thief.getInventory().setItem(1, s.rod(0));
			s.player.getInventory().setItem(0, ItemStack.EMPTY);
			Chamber.use(thief, 1);
			s.check(thief.fishing == null, "the linked rod doesn't cast for someone else");
		}).thenIdle(60).thenExecute(() -> {
			s.assertStillSet("after another player used the rod");
			s.player.getInventory().setItem(0, thief.getInventory().getItem(1));
			Chamber.use(s.player, 0);
		}).thenIdle(20).thenExecute(s::assertFired).thenSucceed();
	}

	@GameTest(maxTicks = 600)
	public void aLostRodCanBeReplaced(GameTestHelper h) {
		Setup s = new Setup(h);
		s.set().thenExecute(() -> s.chamber.castOntoPlate(s.player, 1)).thenIdle(45).thenExecute(() -> {
			s.check(s.chamber.held(), "still held");
			s.check(s.chamber.link().rod().orElseThrow().equals(RodTag.get(s.rod(1))), "rod 1 took over the link");
			Chamber.use(s.player, 0);
			s.check(RodTag.get(s.rod(0)) == null && s.player.fishing != s.hook, "rod 0 is plain and casts");
		}).thenIdle(45).thenExecute(() -> {
			s.assertStillSet("after using the old rod");
			Chamber.teleport(s.player, h.getLevel(), s.chamber.base.getX() + 300, 100, s.chamber.base.getZ());
			Chamber.use(s.player, 1);
		}).thenIdle(20).thenExecute(s::assertFired).thenSucceed();
	}

	@GameTest(maxTicks = 2000)
	public void holdsPastTheSixtySecondTimeoutAndItemSwaps(GameTestHelper h) {
		Setup s = new Setup(h);
		s.set().thenIdle(1300).thenExecute(() -> {
			s.assertStillSet("after 65 seconds");
			s.check(s.hook.isAlive(), "bobber is still out");
			s.player.getInventory().setSelectedSlot(8);
		}).thenIdle(45).thenExecute(() -> {
			s.check(s.hook.isRemoved(), "putting the rod away removes the bobber, as in vanilla");
			s.assertStillSet("after putting the rod away");
			Chamber.use(s.player, 0);
		}).thenIdle(20).thenExecute(s::assertFired).thenSucceed();
	}

	@GameTest(maxTicks = 600)
	public void ordinaryFishingIsUntouched(GameTestHelper h) {
		Setup s = new Setup(h);
		new Steps(h).thenIdle(40).thenExecute(() -> {
			Chamber.use(s.player, 0);
			s.hook = s.player.fishing;
		}).thenIdle(20).thenExecute(() -> {
			Chamber.use(s.player, 1);
			s.check(s.hook.isRemoved() && s.player.fishing == null, "an ordinary loaded bobber is still reeled in by any rod");
			s.check(ItemStack.matches(s.rod(0), new ItemStack(Items.FISHING_ROD)), "no tags on ordinary rods");
			h.getLevel().destroyBlock(s.chamber.trapdoor(), false);
			s.chamber.castOntoPlate(s.player, 0);
		}).thenIdle(30).thenExecute(() -> {
			s.check(ChamberLinks.isPowered(h.getLevel().getBlockState(s.chamber.plate())), "plain plate is pressed");
			s.check(s.chamber.link() == null && RodTag.get(s.rod(0)) == null, "a plate with no trapdoor never links");
			Chamber.use(s.player, 1);
		}).thenIdle(45).thenExecute(() -> {
			s.check(!ChamberLinks.isPowered(h.getLevel().getBlockState(s.chamber.plate())), "plain plate releases as in vanilla");
			// An unloaded bobber that isn't on a chamber doesn't eat another rod's click.
			Chamber.use(s.player, 0);
			s.goToNether();
		}).thenIdle(60).thenExecute(() -> {
			Chamber.use(s.player, 1);
			s.check(s.player.fishing != null && s.player.fishing.isAlive() && s.player.fishing.level() == s.nether(), "rod 1 casts on the first click");
		}).thenSucceed();
	}

	@GameTest(maxTicks = 600)
	public void linkFollowsTheCastingRodAndKeepsItsOwnData(GameTestHelper h) {
		Setup s = new Setup(h);
		ItemStack fancy = new ItemStack(Items.FISHING_ROD);
		fancy.set(DataComponents.CUSTOM_NAME, Component.literal("Home"));
		fancy.set(DataComponents.LORE, new ItemLore(List.of(Component.literal("Mine"))));
		CustomData.update(DataComponents.CUSTOM_DATA, fancy, tag -> tag.putInt("other_mod", 7));
		fancy.setDamageValue(5);
		ItemStack before = fancy.copy();
		s.player.getInventory().setItem(0, fancy);
		new Steps(h).thenIdle(40).thenExecute(() -> {
			s.chamber.castOntoPlate(s.player, 0);
			// Swap to another rod while the bobber is still in the air.
			s.player.getInventory().setSelectedSlot(1);
		}).thenIdle(25).thenExecute(() -> {
			s.check(RodTag.get(fancy) != null && RodTag.get(s.rod(1)) == null, "the rod that cast is the one linked");
			s.check(fancy.get(DataComponents.LORE).lines().size() == 2, "own lore kept");
			var ops = h.getLevel().registryAccess().createSerializationContext(NbtOps.INSTANCE);
			Tag saved = ItemStack.CODEC.encodeStart(ops, fancy).getOrThrow();
			s.player.getInventory().setItem(0, ItemStack.CODEC.parse(ops, saved).getOrThrow());
			s.player.getInventory().setSelectedSlot(8);
		}).thenIdle(30).thenExecute(() -> {
			Chamber.use(s.player, 0);
			s.check(ItemStack.matches(s.rod(0), before), "after firing, a saved-and-loaded rod is exactly what it was");
		}).thenIdle(5).thenExecute(() -> s.check(!s.chamber.held(), "fired")).thenSucceed();
	}

	@GameTest
	public void linksAreSavedToDiskAndStasisLatchChambersImport(GameTestHelper h) throws Exception {
		MinecraftServer server = h.getLevel().getServer();
		LinkData.Link link = new LinkData.Link(GlobalPos.of(Level.END, new BlockPos(1, 2, 3)), UUID.randomUUID(), Optional.of(UUID.randomUUID()), LinkData.Kind.PEARL);
		LinkData.get(server).put(link);
		server.getDataStorage().saveAndJoin();
		var folder = server.getWorldPath(LevelResource.DATA);
		try (SavedDataStorage reopened = new SavedDataStorage(folder, DataFixers.getDataFixer(), server.registryAccess())) {
			h.assertTrue(link.equals(reopened.get(LinkData.TYPE).ofRod(link.rod().orElseThrow())), "link reads back from disk");
		}
		LinkData.get(server).remove(link);

		// A latches.dat exactly as Stasis Latch writes it: dimension, pos, owner.
		UUID owner = UUID.randomUUID();
		CompoundTag latch = new CompoundTag();
		latch.putString("dimension", "minecraft:overworld");
		latch.putIntArray("pos", new int[] {5, 6, 7});
		latch.store("owner", net.minecraft.core.UUIDUtil.CODEC, owner);
		CompoundTag file = new CompoundTag();
		file.store("latches", Codec.list(CompoundTag.CODEC), List.of(latch));
		var imported = LinkData.StasisLatchFile.TYPE.codec().parse(NbtOps.INSTANCE, file).getOrThrow();
		h.assertTrue(imported.links.equals(List.of(new LinkData.Link(GlobalPos.of(Level.OVERWORLD, new BlockPos(5, 6, 7)), owner, Optional.empty(), LinkData.Kind.UNKNOWN))), "Stasis Latch entry is read");
		server.getDataStorage().set(LinkData.StasisLatchFile.TYPE, imported);
		LinkData fresh = new LinkData();
		fresh.importStasisLatch(server);
		h.assertTrue(fresh.rodless(owner).size() == 1, "Stasis Latch chamber imported");
		fresh.remove(fresh.rodless(owner).getFirst());
		fresh.importStasisLatch(server);
		h.assertTrue(fresh.all().isEmpty(), "imported only once");
		h.succeed();
	}

	@GameTest(maxTicks = 600)
	public void importedChamberFiresWithAnyOfTheOwnersRods(GameTestHelper h) {
		Setup s = new Setup(h);
		s.set().thenExecute(() -> s.player.getInventory().setSelectedSlot(8)).thenIdle(5).thenExecute(() -> {
			LinkData data = LinkData.get(s.server);
			LinkData.Link link = s.chamber.link();
			data.put(new LinkData.Link(link.plate(), link.owner(), Optional.empty(), LinkData.Kind.UNKNOWN));
			s.goToNether();
		}).thenIdle(60).thenExecute(() -> {
			s.assertStillSet("as an imported chamber");
			Chamber.use(s.player, 2);
		}).thenIdle(20).thenExecute(s::assertFired).thenSucceed();
	}
}
