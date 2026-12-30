package io.github.rodbound;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.UseCooldown;
import org.jspecify.annotations.Nullable;

/** The mark a linked rod carries: a link id in its custom data, and a tooltip line so players can tell rods apart. */
public final class RodTag {
	private static final String KEY = "rodbound:link";
	public static Component line(LinkData.Kind kind) {
		return Component.literal(kind.tooltip).withStyle(style -> style.withColor(
				kind == LinkData.Kind.REDSTONE ? ChatFormatting.RED : ChatFormatting.AQUA).withItalic(false));
	}

	private static boolean isOurLine(Component line) {
		for (LinkData.Kind kind : LinkData.Kind.values()) {
			if (line.equals(line(kind))) {
				return true;
			}
		}
		return false;
	}

	private RodTag() {
	}

	public static @Nullable UUID get(ItemStack rod) {
		CustomData data = rod.get(DataComponents.CUSTOM_DATA);
		return data == null ? null : data.copyTag().read(KEY, UUIDUtil.CODEC).orElse(null);
	}

	static void set(ItemStack rod, UUID id, LinkData.Kind kind) {
		clear(rod);
		CustomData.update(DataComponents.CUSTOM_DATA, rod, tag -> tag.store(KEY, UUIDUtil.CODEC, id));
		sync(rod, kind);
	}

	/** Gives a linked rod the tooltip for its chamber's kind, and the combat cooldown group if it's a pearl chamber. */
	static void sync(ItemStack rod, LinkData.Kind kind) {
		ItemLore lore = rod.getOrDefault(DataComponents.LORE, ItemLore.EMPTY);
		List<Component> lines = new ArrayList<>(lore.lines());
		lines.removeIf(RodTag::isOurLine);
		if (lines.size() < ItemLore.MAX_LINES) {
			lines.add(line(kind));
		}
		if (!lines.equals(lore.lines())) {
			rod.set(DataComponents.LORE, new ItemLore(lines));
		}
		UseCooldown cooldown = rod.get(DataComponents.USE_COOLDOWN);
		if (kind.restricted() && cooldown == null) {
			rod.set(DataComponents.USE_COOLDOWN, Combat.COMPONENT);
		} else if (!kind.restricted() && Combat.COMPONENT.equals(cooldown)) {
			rod.remove(DataComponents.USE_COOLDOWN);
		}
	}

	/** Puts the rod back exactly as it was, keeping any other custom data or lore. */
	static void clear(ItemStack rod) {
		if (get(rod) == null) {
			return;
		}
		CustomData.update(DataComponents.CUSTOM_DATA, rod, tag -> tag.remove(KEY));
		List<Component> lines = new ArrayList<>(rod.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines());
		lines.removeIf(RodTag::isOurLine);
		rod.set(DataComponents.LORE, lines.isEmpty() ? ItemLore.EMPTY : new ItemLore(lines));
		if (Combat.COMPONENT.equals(rod.get(DataComponents.USE_COOLDOWN))) {
			rod.remove(DataComponents.USE_COOLDOWN);
		}
	}
}
