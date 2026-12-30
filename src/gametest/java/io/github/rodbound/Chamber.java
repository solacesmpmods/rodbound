package io.github.rodbound;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.Vec3;
import org.slf4j.LoggerFactory;

/** A real stasis chamber (soul sand bubble column, trapdoor, wooden plate) and simulated players to use it. */
final class Chamber {
	private static int nextSite;

	final ServerLevel level;
	final BlockPos base;
	ThrownEnderpearl pearl;

	/** Refers to a chamber that was already built. */
	Chamber(ServerLevel level, BlockPos base, boolean existing) {
		this.level = level;
		this.base = base;
	}

	Chamber(ServerLevel level, BlockPos base) {
		this.level = level;
		this.base = base;
		level.getChunkAt(base);
		for (BlockPos p : BlockPos.betweenClosed(base.offset(-4, -1, -4), base.offset(4, -1, 4))) {
			level.setBlock(p, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
		}
		for (int y = 0; y <= 3; y++) {
			for (int x = -1; x <= 1; x++) {
				for (int z = -1; z <= 1; z++) {
					level.setBlock(base.offset(x, y, z), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
				}
			}
		}
		level.setBlock(base, Blocks.SOUL_SAND.defaultBlockState(), Block.UPDATE_ALL);
		for (int y = 1; y <= 3; y++) {
			level.setBlock(base.above(y), Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
		}
		level.setBlock(trapdoor(), Blocks.OAK_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.FACING, Direction.EAST), Block.UPDATE_ALL);
		level.setBlock(plate(), Blocks.OAK_PRESSURE_PLATE.defaultBlockState(), Block.UPDATE_ALL);
	}

	/** A spot far from every other test, so chunks really unload. */
	static BlockPos site() {
		return new BlockPos(10_000 + 1_000 * nextSite++, 100, 10_000);
	}

	BlockPos trapdoor() {
		return base.above(4);
	}

	BlockPos plate() {
		return base.offset(1, 4, 0);
	}

	boolean held() {
		return ChamberLinks.isPowered(level.getBlockState(plate())) && level.getBlockState(trapdoor()).getValue(TrapDoorBlock.OPEN);
	}

	/** For failure messages: what is on or around the plate. */
	String describe() {
		if (!level.isLoaded(plate())) {
			return " [chunk not loaded]";
		}
		return " [plate " + ChamberLinks.isPowered(level.getBlockState(plate())) + ", link " + link() + ", near: "
				+ level.getEntities((net.minecraft.world.entity.Entity) null, ChamberLinks.touchBox(plate()).inflate(1)).stream()
				.map(e -> e.getType().toShortString() + e.position().subtract(Vec3.atLowerCornerOf(plate()))).toList() + "]";
	}

	LinkData.Link link() {
		return LinkData.get(level.getServer()).atPlate(GlobalPos.of(level.dimension(), plate()));
	}

	boolean playerIsHere(ServerPlayer player) {
		return player.level() == level && player.distanceToSqr(Vec3.atCenterOf(trapdoor())) < 9;
	}

	/** Stands the player a few blocks from the chamber. */
	void visit(ServerPlayer player) {
		teleport(player, level, base.getX() + 4.5, base.getY(), base.getZ() + 4.5);
	}

	static void teleport(ServerPlayer player, ServerLevel level, double x, double y, double z) {
		player.teleportTo(level, x, y, z, java.util.Set.of(), 0, 0, true);
		// Normally the player's connection does this when it ticks.
		level.getChunkSource().move(player);
	}

	void throwPearl(ServerPlayer owner) {
		pearl = new ThrownEnderpearl(level, owner, new ItemStack(Items.ENDER_PEARL));
		pearl.snapTo(base.getX() + 0.5, base.getY() + 2, base.getZ() + 0.5);
		pearl.setDeltaMovement(Vec3.ZERO);
		level.addFreshEntity(pearl);
	}

	/** Casts with a real rod use, then lets the bobber fall onto the plate. */
	FishingHook castOntoPlate(ServerPlayer player, int slot) {
		FishingHook before = player.fishing;
		use(player, slot);
		FishingHook hook = player.fishing;
		if (hook == null) {
			throw new net.minecraft.gametest.framework.GameTestAssertException(net.minecraft.network.chat.Component.literal("no bobber after casting; before: " + before
					+ " chamber " + link()), 0);
		}
		hook.snapTo(plate().getX() + 0.5, plate().getY() + 0.8, plate().getZ() + 0.5);
		hook.setDeltaMovement(Vec3.ZERO);
		return hook;
	}

	/** The same server call a right-click packet makes, so every mod's item hooks run too. */
	static void use(ServerPlayer player, int slot) {
		player.getInventory().setSelectedSlot(slot);
		player.gameMode.useItem(player, player.level(), player.getMainHandItem(), InteractionHand.MAIN_HAND);
	}

	static ServerPlayer join(ServerLevel level, GameProfile profile, boolean load) {
		CommonListenerCookie cookie = new CommonListenerCookie(profile, 0, ClientInformation.createDefault(), false);
		ServerPlayer player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
		Connection connection = new Connection(PacketFlow.SERVERBOUND);
		new EmbeddedChannel(connection);
		var players = level.getServer().getPlayerList();
		// Same order as vanilla's PrepareSpawnTask.
		var data = load ? players.loadPlayerData(player.nameAndId())
				.map(tag -> TagValueInput.create(new ProblemReporter.ScopedCollector(LoggerFactory.getLogger("test")), level.registryAccess(), tag))
				.orElseThrow() : null;
		if (data != null) {
			player.load(data);
		}
		players.placeNewPlayer(connection, player, cookie);
		player.setGameMode(GameType.SURVIVAL);
		if (data != null) {
			player.loadAndSpawnEnderPearls(data);
		}
		return player;
	}

	static ServerPlayer join(ServerLevel level) {
		UUID id = UUID.randomUUID();
		ServerPlayer player = join(level, new GameProfile(id, "t" + id.toString().substring(0, 8)), false);
		for (int slot = 0; slot < 3; slot++) {
			player.getInventory().setItem(slot, new ItemStack(Items.FISHING_ROD));
		}
		return player;
	}
}
