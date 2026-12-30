package io.github.rodbound;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** Two players, three chambers and hundreds of random actions, checked after each one against a simple model. */
public class StressGameTest {
	private record Holder(int player, int slot) {
	}

	@GameTest(maxTicks = 20_000)
	public void randomActionsAlwaysMatchTheRules(GameTestHelper h) {
		long seed = Long.getLong("rodbound.seed", System.nanoTime());
		Rodbound.LOGGER.info("Stress test seed {}", seed);
		Random random = new Random(seed);
		ServerLevel level = h.getLevel();
		ServerLevel nether = level.getServer().getLevel(Level.NETHER);
		level.getServer().getPlayerList().setViewDistance(6);
		level.getServer().getPlayerList().setSimulationDistance(5);
		BlockPos site = Chamber.site();
		List<Chamber> chambers = List.of(new Chamber(level, site), new Chamber(level, site.offset(0, 0, 10)), new Chamber(level, site.offset(10, 0, 0)));
		for (int x = -1; x <= 1; x++) {
			for (int z = -1; z <= 1; z++) {
				level.setChunkForced((site.getX() >> 4) + x, (site.getZ() >> 4) + z, true);
			}
		}
		ServerPlayer[] players = {Chamber.join(level), Chamber.join(level)};
		for (ServerPlayer player : players) {
			chambers.getFirst().visit(player);
		}
		Map<Integer, Holder> model = new HashMap<>();
		String[] last = {""};
		Steps steps = new Steps(h).thenIdle(60);
		for (int i = 0; i < 400; i++) {
			int step = i;
			steps.thenExecute(() -> {
				int p = random.nextInt(2);
				int slot = random.nextInt(3);
				int c = random.nextInt(3);
				ServerPlayer player = players[p];
				Holder me = new Holder(p, slot);
				int action = random.nextInt(10);
				last[0] += "\n" + step + ": player " + p + " slot " + slot + " chamber " + c + " action " + action;
				FishingHook out = player.fishing;
				boolean mustCast = out == null || out.isRemoved() || out.level() != player.level() || ChamberLinks.isHolding(level, out);
				if (action <= 3) {
					if (model.containsValue(me)) {
						Chamber.use(player, slot);
						model.values().remove(me);
						last[0] += " -> fire";
					} else if (action <= 2 && player.level() == level) {
						Chamber.use(player, slot);
						h.assertTrue(!mustCast || player.fishing != null && player.fishing != out, "unlinked rod must cast" + last[0]);
						if (player.fishing != null) {
							player.fishing.snapTo(chambers.get(c).plate().getX() + 0.5, chambers.get(c).plate().getY() + 0.8, chambers.get(c).plate().getZ() + 0.5);
							player.fishing.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
							if (!model.containsKey(c) || model.get(c).player() == p) {
								model.put(c, me);
							}
							last[0] += " -> set";
							if (random.nextInt(3) == 0) {
								// Moved in the inventory while the bobber is falling.
								player.getInventory().setItem(slot, player.getInventory().getItem(slot).copy());
							}
						}
					} else {
						Chamber.use(player, slot);
						h.assertTrue(!mustCast || player.fishing != null && player.fishing != out, "unlinked rod must cast" + last[0]);
						if (player.fishing != null) {
							player.fishing.discard();
						}
					}
				} else if (action == 4) {
					Chamber.teleport(player, player.level() == level ? nether : level, site.getX() + (random.nextBoolean() ? 4.5 : 200), 100, site.getZ() + 4.5);
					if (player.level() == level) {
						chambers.getFirst().visit(player);
					}
				} else if (action == 5) {
					player.getInventory().setSelectedSlot(8);
				} else if (action == 6) {
					// Re-create the stack, as saving, chests and inventory clicks do.
					player.getInventory().setItem(slot, player.getInventory().getItem(slot).copy());
				} else if (action == 7) {
					Chamber chamber = chambers.get(c);
					level.getEntitiesOfClass(FishingHook.class, ChamberLinks.touchBox(chamber.plate())).forEach(FishingHook::discard);
					level.destroyBlock(chamber.plate(), false);
					level.setBlock(chamber.plate(), Blocks.OAK_PRESSURE_PLATE.defaultBlockState(), Block.UPDATE_ALL);
					model.remove(c);
				} else if (action == 8) {
					// The other player tries this rod.
					ServerPlayer other = players[1 - p];
					ItemStack mine = player.getInventory().getItem(slot);
					if (model.containsValue(me)) {
						FishingHook before = other.fishing;
						other.getInventory().setItem(7, mine);
						Chamber.use(other, 7);
						other.getInventory().setItem(7, ItemStack.EMPTY);
						h.assertTrue(other.fishing == before, "someone else's linked rod must do nothing" + last[0]);
					}
				}
			}).thenIdle(30).thenExecute(() -> {
				LinkData data = LinkData.get(level.getServer());
				for (int c = 0; c < 3; c++) {
					Chamber chamber = chambers.get(c);
					Holder holder = model.get(c);
					String where = "chamber " + c + " expected " + holder + chamber.describe() + last[0].substring(Math.max(0, last[0].length() - 900));
					h.assertTrue(chamber.held() == (holder != null), "wrong held state: " + where);
					h.assertTrue((chamber.link() != null) == (holder != null), "wrong link: " + where);
					if (holder != null) {
						UUID id = RodTag.get(players[holder.player()].getInventory().getItem(holder.slot()));
						h.assertTrue(id != null && data.ofRod(id) == chamber.link(), "link isn't on the right rod: " + where);
						h.assertTrue(chamber.link().owner().equals(players[holder.player()].getUUID()), "wrong owner: " + where);
					}
				}
			});
		}
		steps.thenSucceed();
	}
}
