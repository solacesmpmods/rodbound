package io.github.rodbound;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jspecify.annotations.Nullable;

/** Added to every bobber: which rod cast it, and which link it made, if any. */
public interface RodHook {
	@Nullable Cast rodbound$cast();

	void rodbound$setCast(Cast cast);

	@Nullable UUID rodbound$link();

	void rodbound$setLink(UUID link);

	/**
	 * Tells the casting rod apart from the player's other rods, even identical ones, by object identity.
	 * Moving a rod in the inventory replaces its stack with a copy, so the others are remembered too: a
	 * rod that is none of them must be the one that cast.
	 */
	record Cast(ItemStack rod, ItemStack snapshot, List<ItemStack> others) {
		static Cast of(ServerPlayer player, ItemStack rod) {
			List<ItemStack> others = rods(player);
			others.removeIf(other -> other == rod);
			return new Cast(rod, rod.copy(), others);
		}

		/** @return the casting rod as it is now, or null if the player no longer has it */
		@Nullable ItemStack find(ServerPlayer player) {
			ItemStack moved = null;
			for (ItemStack candidate : rods(player)) {
				if (candidate == rod) {
					return candidate;
				}
				if (others.stream().noneMatch(other -> other == candidate)
						&& (moved == null || ItemStack.isSameItemSameComponents(candidate, snapshot))) {
					moved = candidate;
				}
			}
			return moved;
		}

		private static List<ItemStack> rods(ServerPlayer player) {
			List<ItemStack> rods = new ArrayList<>();
			Inventory inventory = player.getInventory();
			for (int i = 0; i < inventory.getContainerSize(); i++) {
				rods.add(inventory.getItem(i));
			}
			rods.add(player.containerMenu.getCarried());
			rods.removeIf(stack -> !stack.is(Items.FISHING_ROD));
			return rods;
		}
	}
}
