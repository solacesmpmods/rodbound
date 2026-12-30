package io.github.rodbound.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.rodbound.ChamberLinks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.WeightedPressurePlateBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Weighted (gold and iron) plates. One bobber gives either signal 1, so a held plate keeps at least that,
 * as if the bobber were still on it.
 */
@Mixin(WeightedPressurePlateBlock.class)
abstract class WeightedPressurePlateBlockMixin {
	@ModifyReturnValue(method = "getSignalStrength", at = @At("RETURN"))
	private int rodbound$holdLinkedPlate(int signal, Level level, BlockPos pos) {
		if (level instanceof ServerLevel serverLevel
				&& ChamberLinks.isChamberPlate(((Block) (Object) this).defaultBlockState())
				&& ChamberLinks.checkPlate(serverLevel, pos, signal > 0)) {
			return Math.max(signal, 1);
		}
		return signal;
	}
}
