package io.github.rodbound;

import io.github.rodbound.RodboundGameTest.Setup;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Pearl detection, the combat cooldown and the operator command. The cooldown setting is server-wide, so
 * everything that changes it runs in one sequence.
 */
public class CombatGameTest {
	private static void run(MinecraftServer server, String command) {
		server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command);
	}

	private static Chamber machine(GameTestHelper h, Setup s, int dx) {
		Chamber machine = new Chamber(h.getLevel(), s.chamber.base.offset(dx, 0, 0));
		h.getLevel().setChunkForced(machine.base.getX() >> 4, machine.base.getZ() >> 4, true);
		return machine;
	}

	private static boolean hasLine(ItemStack rod, LinkData.Kind kind) {
		return rod.getOrDefault(DataComponents.LORE, net.minecraft.world.item.component.ItemLore.EMPTY).lines().contains(RodTag.line(kind));
	}

	private static void hit(ServerPlayer victim, net.minecraft.world.damagesource.DamageSource source) {
		victim.invulnerableTime = 0;
		// A real client confirms it has loaded after joining or changing dimension; simulated ones can't.
		victim.hasChangedDimension();
		for (int i = 0; i < 100; i++) {
			victim.connection.tickClientLoadTimeout();
		}
		victim.setHealth(victim.getMaxHealth());
		victim.hurtServer(victim.level(), source, 1.0F);
	}

	@GameTest(maxTicks = 1200)
	public void pearlDetectionAndRadius(GameTestHelper h) {
		Setup s = new Setup(h);
		// 32 blocks east of the first chamber's pearl.
		Chamber machine = machine(h, s, 32);
		s.set().thenExecute(() -> machine.castOntoPlate(s.player, 1)).thenIdle(45).thenExecute(() -> {
			s.check(machine.link() != null, "machine linked" + machine.describe());
			s.check(machine.link().kind() == LinkData.Kind.REDSTONE, "no pearl within 16 blocks: redstone machine");
			s.check(hasLine(s.rod(1), LinkData.Kind.REDSTONE) && !hasLine(s.rod(1), LinkData.Kind.PEARL), "redstone machine tooltip");
			s.check(s.rod(1).get(DataComponents.USE_COOLDOWN) == null, "redstone rod has no combat cooldown group");
			s.check(hasLine(s.rod(0), LinkData.Kind.PEARL) && Combat.COMPONENT.equals(s.rod(0).get(DataComponents.USE_COOLDOWN)), "pearl rod tooltip and group");
			// The pearl counts once the radius reaches it. Fine to change: other tests' chambers are 1000 blocks apart,
			// and the other machines in this class are 48 blocks from their pearls.
			run(s.server, "rodbound pearlradius 40");
		}).thenIdle(45).thenExecute(() -> {
			s.check(machine.link().kind() == LinkData.Kind.PEARL, "radius 40 finds the pearl and upgrades the link");
			s.check(hasLine(s.rod(1), LinkData.Kind.PEARL) && !hasLine(s.rod(1), LinkData.Kind.REDSTONE), "tooltip updated in place");
			run(s.server, "rodbound pearlradius 16");
			s.chamber.pearl.discard();
		}).thenIdle(45).thenExecute(() -> {
			s.check(s.chamber.link().kind() == LinkData.Kind.PEARL, "removing the pearl never downgrades");
			s.check(RodboundState.get(s.server).pearlRadius() == 16, "radius reset");
		}).thenSucceed();
	}

	/** Distance in blocks, not chunks: a pearl just over a chunk border counts, one far away in the same chunk doesn't. */
	@GameTest
	public void pearlCheckIsSixteenBlocks(GameTestHelper h) {
		net.minecraft.server.level.ServerLevel level = h.getLevel();
		h.assertTrue(new RodboundState().pearlRadius() == 16, "default is 16 blocks");
		net.minecraft.core.BlockPos site = Chamber.site();
		// The first block of a chunk, so x - 1 is in the next chunk over and x + 15 in the same one.
		net.minecraft.core.BlockPos plate = new net.minecraft.core.BlockPos(site.getX() >> 4 << 4, site.getY(), site.getZ() >> 4 << 4);
		for (int x = -1; x <= 1; x++) {
			level.getChunk((plate.getX() >> 4) + x, plate.getZ() >> 4);
		}
		Object[][] cases = {
				{new net.minecraft.world.phys.Vec3(-2, 0, 0), true, "2 blocks away, other chunk"},
				{new net.minecraft.world.phys.Vec3(-15.4, 0, 0), true, "15.4 blocks away, other chunk"},
				{new net.minecraft.world.phys.Vec3(0, 15.4, 0), true, "15.4 blocks above"},
				{new net.minecraft.world.phys.Vec3(15.6, 0, 0), false, "15.6 blocks away, same chunk"},
				{new net.minecraft.world.phys.Vec3(-12, 0, 12), false, "17 blocks diagonally"},
				{new net.minecraft.world.phys.Vec3(0, -20, 0), false, "20 blocks below"}};
		for (Object[] c : cases) {
			var pearl = new net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl(
					net.minecraft.world.entity.EntityTypes.ENDER_PEARL, level);
			pearl.snapTo(net.minecraft.world.phys.Vec3.atCenterOf(plate).add((net.minecraft.world.phys.Vec3) c[0]));
			level.addFreshEntity(pearl);
			boolean found = ChamberLinks.pearlNearby(level, plate, 16);
			pearl.discard();
			h.assertTrue(found == (boolean) c[1], c[2] + ": expected " + c[1]);
		}
		h.succeed();
	}

	@GameTest(maxTicks = 1200)
	public void unclassifiedChambersAreDecidedWhenChecked(GameTestHelper h) {
		Setup s = new Setup(h);
		Chamber machine = machine(h, s, 48);
		s.set().thenExecute(() -> {
			machine.visit(s.player);
			machine.castOntoPlate(s.player, 1);
		}).thenIdle(30).thenExecute(() -> {
			s.check(machine.link() != null, "machine linked" + machine.describe());
			LinkData data = LinkData.get(s.server);
			// As a 1.0.1 save loads: no kind, old tooltip.
			for (Chamber c : new Chamber[] {s.chamber, machine}) {
				data.put(c.link().withKind(LinkData.Kind.UNKNOWN));
			}
			for (int slot = 0; slot < 2; slot++) {
				s.rod(slot).set(DataComponents.LORE, new net.minecraft.world.item.component.ItemLore(java.util.List.of(RodTag.line(LinkData.Kind.UNKNOWN))));
				s.rod(slot).remove(DataComponents.USE_COOLDOWN);
			}
		}).thenIdle(45).thenExecute(() -> {
			s.check(s.chamber.link().kind() == LinkData.Kind.PEARL && hasLine(s.rod(0), LinkData.Kind.PEARL), "old chamber with a pearl becomes a pearl chamber");
			s.check(machine.link().kind() == LinkData.Kind.REDSTONE && hasLine(s.rod(1), LinkData.Kind.REDSTONE), "old chamber without one becomes a redstone machine");
			s.check(!hasLine(s.rod(0), LinkData.Kind.UNKNOWN) && s.rod(0).get(DataComponents.LORE).lines().size() == 1, "old tooltip replaced, not added to");
		}).thenSucceed();
	}

	@GameTest(maxTicks = 3000)
	public void combatBlocksOnlyPearlChambers(GameTestHelper h) {
		Setup s = new Setup(h);
		ServerPlayer enemy = Chamber.join(h.getLevel());
		s.chamber.visit(enemy);
		// Three chunks away, out of reach of the radius test running alongside.
		Chamber machine = machine(h, s, 48);
		ItemStack[] rod0 = new ItemStack[1];
		s.set().thenExecute(() -> {
			machine.visit(s.player);
			machine.castOntoPlate(s.player, 1);
		}).thenIdle(45).thenExecute(() -> {
			s.check(machine.link() != null && machine.link().kind() == LinkData.Kind.REDSTONE, "machine is a redstone machine" + machine.describe());
			s.chamber.visit(s.player);
		}).thenExecute(() -> {
			s.check(RodboundState.get(s.server).combatTicks() == 15 * 60 * 20, "default cooldown is 15 minutes");
			hit(s.player, h.getLevel().damageSources().mobAttack(new net.minecraft.world.entity.animal.chicken.Chicken(net.minecraft.world.entity.EntityTypes.CHICKEN, h.getLevel())));
			hit(s.player, h.getLevel().damageSources().generic());
			s.check(Combat.remaining(s.server, s.player.getUUID()) == 0, "mobs and the world don't start combat");
			hit(s.player, h.getLevel().damageSources().playerAttack(enemy));
			long left = Combat.remaining(s.server, s.player.getUUID());
			s.check(left > 15 * 60 * 20 - 5 && Combat.remaining(s.server, enemy.getUUID()) > 0, "being hit puts both players in combat");
			s.check(s.player.getCooldowns().isOnCooldown(s.rod(0)), "pearl rod shows the cooldown");
			s.check(!s.player.getCooldowns().isOnCooldown(s.rod(1)) && !s.player.getCooldowns().isOnCooldown(s.rod(2)), "redstone and plain rods don't");
			s.goToNether();
			Chamber.use(s.player, 0);
		}).thenIdle(30).thenExecute(() -> {
			s.assertStillSet("after trying the pearl rod in combat");
			s.check(s.player.level() != h.getLevel(), "not teleported");
			// Even if the client's cooldown were missing, the server refuses.
			s.player.getCooldowns().removeCooldown(Combat.GROUP);
			Chamber.use(s.player, 0);
		}).thenIdle(30).thenExecute(() -> {
			s.assertStillSet("after using it with the cooldown removed");
			s.check(s.player.getCooldowns().isOnCooldown(s.rod(0)), "cooldown display restored");
			Chamber.use(s.player, 1);
			Chamber.use(s.player, 2);
			s.check(s.player.fishing != null && s.player.fishing.isAlive(), "a plain rod casts in combat");
		}).thenIdle(30).thenExecute(() -> {
			s.check(!machine.held() && machine.link() == null, "redstone machine fires in combat");
			// Combat survives logging out and back in.
			s.server.getPlayerList().remove(s.player);
		}).thenIdle(10).thenExecute(() -> {
			s.player = Chamber.join(s.server.getLevel(net.minecraft.world.level.Level.NETHER), s.player.getGameProfile(), true);
			rod0[0] = s.rod(0);
		}).thenIdle(25).thenExecute(() -> {
			s.check(Combat.remaining(s.server, s.player.getUUID()) > 0, "still in combat after relog");
			s.check(s.player.getCooldowns().isOnCooldown(rod0[0]) && RodTag.get(rod0[0]) != null, "cooldown shown again after relog");
			Chamber.use(s.player, 0);
		}).thenIdle(20).thenExecute(() -> {
			s.assertStillSet("after relog");
			run(s.server, "rodbound combatcooldown 2s");
			s.check(Combat.remaining(s.server, s.player.getUUID()) <= 40, "lowering the cooldown shortens current combat");
		}).thenIdle(70).thenExecute(() -> {
			s.check(Combat.remaining(s.server, s.player.getUUID()) == 0 && !s.player.getCooldowns().isOnCooldown(s.rod(0)), "combat over");
			Chamber.use(s.player, 0);
		}).thenIdle(25).thenExecute(() -> {
			s.assertFired();
			s.check(ItemStack.matches(s.rod(0), new ItemStack(Items.FISHING_ROD)), "fired rod is plain, cooldown group gone");
			// Projectiles count, and the shooter is tagged too.
			run(s.server, "rodbound combatcooldown 15m");
			Arrow arrow = new Arrow(h.getLevel(), enemy, new ItemStack(Items.ARROW), null);
			hit(s.player, h.getLevel().damageSources().arrow(arrow, enemy));
			s.check(Combat.remaining(s.server, s.player.getUUID()) > 0, "an arrow from a player starts combat");
			// Dying ends your own combat; the killer stays in it.
			hit(s.player, h.getLevel().damageSources().generic());
			s.player.invulnerableTime = 0;
			s.player.hurtServer(h.getLevel(), h.getLevel().damageSources().playerAttack(enemy), 1000);
			s.check(s.player.isDeadOrDying(), "killed");
			s.check(Combat.remaining(s.server, s.player.getUUID()) == 0, "death ends combat");
			s.check(Combat.remaining(s.server, enemy.getUUID()) > 0, "killer stays in combat");
			run(s.server, "rodbound combat clear " + enemy.getGameProfile().name());
			s.check(Combat.remaining(s.server, enemy.getUUID()) == 0, "combat clear works");
			run(s.server, "rodbound combatcooldown 0");
			hit(enemy, h.getLevel().damageSources().playerAttack(s.player));
			s.check(Combat.remaining(s.server, enemy.getUUID()) == 0, "0 turns combat off");
			run(s.server, "rodbound combatcooldown 15m");
			s.server.getPlayerList().remove(enemy);
			s.player = s.server.getPlayerList().respawn(s.player, false, net.minecraft.world.entity.Entity.RemovalReason.KILLED);
		}).thenSucceed();
	}

	@GameTest
	public void commandIsForOperatorsAndParsesTimes(GameTestHelper h) {
		MinecraftServer server = h.getLevel().getServer();
		ServerPlayer player = Chamber.join(h.getLevel());
		CommandSourceStack plain = player.createCommandSourceStack();
		var dispatcher = server.getCommands().getDispatcher();
		var asPlayer = dispatcher.parse("rodbound combatcooldown 1m", plain);
		h.assertTrue(asPlayer.getContext().getCommand() == null || Commands.getParseException(asPlayer) != null, "non-operators can't use it");
		var asOp = dispatcher.parse("rodbound combatcooldown 1m", server.createCommandSourceStack());
		h.assertTrue(asOp.getContext().getCommand() != null, "operators can");
		for (String bad : new String[] {"0", "129"}) {
			var parsed = dispatcher.parse("rodbound pearlradius " + bad, server.createCommandSourceStack());
			h.assertTrue(!parsed.getExceptions().isEmpty() || Commands.getParseException(parsed) != null, "radius " + bad + " rejected");
		}
		int[][] cases = {{RodboundCommand.parseTime("15m"), 18000}, {RodboundCommand.parseTime("90s"), 1800}, {RodboundCommand.parseTime("1h30m"), 108000},
				{RodboundCommand.parseTime("2"), 2400}, {RodboundCommand.parseTime("0"), 0}, {RodboundCommand.parseTime("1H"), 72000},
				{RodboundCommand.parseTime("abc"), -1}, {RodboundCommand.parseTime("5m3"), -1}, {RodboundCommand.parseTime("25h"), -1}, {RodboundCommand.parseTime("m"), -1}};
		for (int[] c : cases) {
			h.assertTrue(c[0] == c[1], "parseTime gave " + c[0] + " expected " + c[1]);
		}
		h.assertTrue(Combat.format(18000).equals("15:00") && Combat.format(108000).equals("1:30:00") && Combat.format(19).equals("0:01"), "format");
		// Settings are saved.
		var ops = server.registryAccess().createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE);
		RodboundState state = new RodboundState();
		state.setPearlRadius(3);
		state.combatEnds.put(player.getUUID(), 1234L);
		var saved = RodboundState.CODEC.encodeStart(ops, state).getOrThrow();
		RodboundState back = RodboundState.CODEC.parse(ops, saved).getOrThrow();
		h.assertTrue(back.pearlRadius() == 3 && back.combatEnds.get(player.getUUID()) == 1234L && back.combatTicks() == 18000, "state round-trips");
		server.getPlayerList().remove(player);
		h.succeed();
	}
}
