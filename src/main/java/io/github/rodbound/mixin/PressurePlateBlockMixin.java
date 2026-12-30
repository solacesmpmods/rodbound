package io.github.rodbound.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.rodbound.ChamberLinks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.PressurePlateBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Every pressed/unpressed decision a plate makes goes through getSignalStrength. */
@Mixin(PressurePlateBlock.class)
abstract class PressurePlateBlockMixin {
	@ModifyReturnValue(method = "getSignalStrength", at = @At("RETURN"))
	private int rodbound$holdLinkedPlate(int signal, Level level, BlockPos pos) {
		if (level instanceof ServerLevel serverLevel
				&& ChamberLinks.isChamberPlate(((Block) (Object) this).defaultBlockState())
				&& ChamberLinks.checkPlate(serverLevel, pos, signal > 0)) {
			return 15;
		}
		return signal;
	}
}
