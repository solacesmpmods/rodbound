package io.github.rodbound;

import io.github.rodbound.RodboundGameTest.Setup;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.TrapDoorBlock;

/** Awkward situations: other players, odd inventories, deaths, worn-out rods, unusual builds. */
public class EdgeCaseGameTest {
	@GameTest(maxTicks = 800)
	public void someoneElsesBobberOnThePlateCannotBlockFiring(GameTestHelper h) {
		Setup s = new Setup(h);
		ServerPlayer other = Chamber.join(h.getLevel());
		s.chamber.visit(other);
		s.set().thenExecute(() -> s.chamber.castOntoPlate(other, 0)).thenIdle(25).thenExecute(() -> {
			s.check(RodTag.get(other.getInventory().getItem(0)) == null, "a held plate doesn't link to another player");
			Chamber.teleport(s.player, h.getLevel(), s.chamber.base.getX() + 300, 100, s.chamber.base.getZ());
			Chamber.use(s.player, 0);
		}).thenIdle(25).thenExecute(s::assertFired).thenSucceed();
	}

	/** A bobber from before a relog still counts as the player's. Clearing it must not cut off their current one. */
	@GameTest(maxTicks = 800)
	public void clearingAnOldBobberKeepsTheCurrentOne(GameTestHelper h) {
		Setup s = new Setup(h);
		s.set().thenExecute(() -> {
			s.player.fishing = null;
			Chamber.use(s.player, 1);
			FishingHook current = s.player.fishing;
			s.check(current != null && s.hook.isAlive(), "old and current bobbers both exist");
			Chamber.use(s.player, 0);
			h.runAfterDelay(3, () -> {
				s.check(s.hook.isRemoved(), "old bobber cleared");
				s.check(current.isRemoved() || s.player.fishing == current, "current bobber still belongs to the player");
			});
		}).thenIdle(20).thenExecute(s::assertFired).thenSucceed();
	}

	/** Real inventory clicks, which copy the stack, while the bobber is still falling. */
	@GameTest(maxTicks = 800)
	public void rodMovedInTheInventoryMidCast(GameTestHelper h) {
		Setup s = new Setup(h);
		new Steps(h).thenIdle(40).thenExecute(() -> {
			s.chamber.castOntoPlate(s.player, 0);
			var menu = s.player.inventoryMenu;
			menu.clicked(36, 0, ContainerInput.PICKUP, s.player);
			menu.clicked(20, 0, ContainerInput.PICKUP, s.player);
			s.player.getInventory().setSelectedSlot(1);
		}).thenIdle(25).thenExecute(() -> {
			ItemStack moved = s.player.inventoryMenu.getSlot(20).getItem();
			s.check(moved.is(Items.FISHING_ROD), "rod 0 was moved");
			s.check(s.chamber.held(), "held");
			s.check(RodTag.get(moved) != null, "the rod that cast is linked, not the one now held");
			s.check(RodTag.get(s.rod(1)) == null, "held rod isn't linked");
		}).thenSucceed();
	}

	@GameTest(maxTicks = 800)
	public void offhandRodAndRealClickPackets(GameTestHelper h) {
		Setup s = new Setup(h);
		new Steps(h).thenIdle(70).thenExecute(() -> {
			s.player.getInventory().setSelectedSlot(8);
			s.player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.FISHING_ROD));
			click(s.player, InteractionHand.OFF_HAND);
			s.check(s.player.fishing != null, "cast from a click packet");
			s.hook = s.player.fishing;
			s.hook.snapTo(s.chamber.plate().getX() + 0.5, s.chamber.plate().getY() + 0.8, s.chamber.plate().getZ() + 0.5);
			s.hook.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
		}).thenIdle(25).thenExecute(() -> {
			s.check(RodTag.get(s.player.getOffhandItem()) != null && s.chamber.held(), "offhand rod linked");
			s.player.getInventory().setSelectedSlot(0);
			click(s.player, InteractionHand.MAIN_HAND);
		}).thenIdle(30).thenExecute(() -> {
			s.check(s.chamber.held(), "main hand rod doesn't fire the offhand rod's chamber");
			click(s.player, InteractionHand.OFF_HAND);
		}).thenIdle(5).thenExecute(() -> s.check(!s.chamber.held() && RodTag.get(s.player.getOffhandItem()) == null, "offhand rod fires")).thenSucceed();
	}

	private static void click(ServerPlayer player, InteractionHand hand) {
		for (int i = 0; i < 100; i++) {
			player.connection.tickClientLoadTimeout();
		}
		player.connection.handleUseItem(new ServerboundUseItemPacket(hand, 1, 0, 0));
	}

	@GameTest(maxTicks = 800)
	public void rodOnItsLastUseStillFires(GameTestHelper h) {
		Setup s = new Setup(h);
		s.rod(0).setDamageValue(s.rod(0).getMaxDamage() - 1);
		s.set().thenExecute(() -> {
			Chamber.use(s.player, 0);
			s.check(s.rod(0).isEmpty(), "rod broke reeling in");
		}).thenIdle(20).thenExecute(s::assertFired).thenSucceed();
	}

	@GameTest(maxTicks = 800)
	public void creativeModeAndDuplicatedRods(GameTestHelper h) {
		Setup s = new Setup(h);
		s.player.setGameMode(GameType.CREATIVE);
		s.set().thenExecute(() -> {
			s.player.getInventory().setItem(2, s.rod(0).copy());
			s.goToNether();
			Chamber.use(s.player, 2);
		}).thenIdle(20).thenExecute(() -> {
			s.assertFired();
			s.goToNether();
			Chamber.use(s.player, 0);
			s.check(s.player.fishing != null && RodTag.get(s.rod(0)) == null, "the copy is a plain rod now");
		}).thenSucceed();
	}

	@GameTest(maxTicks = 800)
	public void ownerDiesAndRespawnsWithTheRod(GameTestHelper h) {
		Setup s = new Setup(h);
		s.set().thenExecute(() -> {
			ItemStack rod = s.rod(0);
			s.player.getInventory().clearContent();
			s.player.kill(h.getLevel());
			s.player = s.server.getPlayerList().respawn(s.player, false, Entity.RemovalReason.KILLED);
			s.player.getInventory().setItem(0, rod);
			s.player.getInventory().setItem(1, new ItemStack(Items.FISHING_ROD));
		}).thenIdle(30).thenExecute(() -> {
			s.check(s.chamber.held(), "chamber survives its owner's death");
			Chamber.use(s.player, 1);
		}).thenIdle(30).thenExecute(() -> {
			s.check(s.chamber.held(), "another rod after respawn doesn't fire");
			Chamber.use(s.player, 0);
		}).thenIdle(45).thenExecute(() -> s.check(!s.chamber.held() && s.chamber.link() == null, "own rod still releases it")).thenSucceed();
	}

	/** Fire, then set the same chamber again at once. The first firing must not undo the second link. */
	@GameTest(maxTicks = 800)
	public void fireAndImmediatelySetAgain(GameTestHelper h) {
		Setup s = new Setup(h);
		s.set().thenExecute(() -> {
			s.chamber.pearl.discard();
			Chamber.use(s.player, 0);
			s.check(!s.chamber.held(), "released on the same tick");
			s.chamber.castOntoPlate(s.player, 0);
		}).thenIdle(60).thenExecute(() -> {
			s.check(s.chamber.held() && s.chamber.link() != null, "set again");
			Chamber.use(s.player, 0);
		}).thenIdle(3).thenExecute(() -> s.check(!s.chamber.held(), "fires again")).thenSucceed();
	}

	/** Every wooden plate and both weighted plates, with the trapdoor beside the plate's support block, across a chunk border. */
	@GameTest(maxTicks = 3000)
	public void everyWoodenPlateAndTrapdoorByTheSupport(GameTestHelper h) {
		Setup s = new Setup(h);
		BlockPos plate = new BlockPos((s.chamber.base.getX() >> 4 << 4) + 15, s.chamber.base.getY() + 4, s.chamber.base.getZ() + 6);
		Steps steps = new Steps(h).thenIdle(40);
		for (Block type : net.minecraft.core.registries.BuiltInRegistries.BLOCK) {
			if (!ChamberLinks.isChamberPlate(type.defaultBlockState())) {
				continue;
			}
			steps.thenExecute(() -> {
				h.getLevel().setBlock(plate.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
				h.getLevel().setBlock(plate.below().east(), Blocks.IRON_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.FACING, Direction.EAST), Block.UPDATE_ALL);
				h.getLevel().setBlock(plate, type.defaultBlockState(), Block.UPDATE_ALL);
				Chamber.use(s.player, 0);
				s.player.fishing.snapTo(plate.getX() + 0.5, plate.getY() + 0.8, plate.getZ() + 0.5);
				s.player.fishing.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
			}).thenIdle(20).thenExecute(() -> {
				s.check(RodTag.get(s.rod(0)) != null, type + " links");
				s.player.getInventory().setSelectedSlot(8);
			}).thenIdle(45).thenExecute(() -> {
				s.check(h.getLevel().getBlockState(plate.below().east()).getValue(TrapDoorBlock.OPEN), type + " holds");
				Chamber.use(s.player, 0);
			}).thenIdle(2).thenExecute(() -> s.check(!h.getLevel().getBlockState(plate.below().east()).getValue(TrapDoorBlock.OPEN), type + " releases"));
		}
		steps.thenSucceed();
	}

	@GameTest(maxTicks = 1200)
	public void lightWeightedPlateChamber(GameTestHelper h) {
		weightedPlateChamber(h, Blocks.LIGHT_WEIGHTED_PRESSURE_PLATE);
	}

	@GameTest(maxTicks = 1200)
	public void heavyWeightedPlateChamber(GameTestHelper h) {
		weightedPlateChamber(h, Blocks.HEAVY_WEIGHTED_PRESSURE_PLATE);
	}

	/** A full chamber with a weighted plate: held without its bobber, ignored by other rods, fired by its own. */
	private static void weightedPlateChamber(GameTestHelper h, Block plate) {
		Setup s = new Setup(h);
		h.getLevel().setBlock(s.chamber.plate(), plate.defaultBlockState(), Block.UPDATE_ALL);
		s.set().thenExecute(() -> {
			s.check(h.getLevel().getBlockState(s.chamber.plate()).getValue(net.minecraft.world.level.block.WeightedPressurePlateBlock.POWER) == 1, "one bobber gives signal 1");
			s.player.getInventory().setSelectedSlot(8);
		}).thenIdle(40).thenExecute(() -> {
			s.check(s.hook.isRemoved() && h.getLevel().getEntitiesOfClass(Entity.class, ChamberLinks.touchBox(s.chamber.plate()), e -> !(e instanceof ServerPlayer)).isEmpty(), "nothing on the plate");
			s.assertStillSet("with nothing on the gold plate");
			s.check(h.getLevel().getBlockState(s.chamber.plate()).getValue(net.minecraft.world.level.block.WeightedPressurePlateBlock.POWER) == 1, "held at signal 1");
			s.goToNether();
			Chamber.use(s.player, 1);
		}).thenIdle(40).thenExecute(() -> {
			s.assertStillSet("after another rod");
			Chamber.use(s.player, 0);
		}).thenIdle(25).thenExecute(s::assertFired).thenSucceed();
	}
}
