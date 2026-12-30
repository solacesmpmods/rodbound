package io.github.rodbound.mixin;

import io.github.rodbound.ChamberLinks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.BasePressurePlateBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BasePressurePlateBlock.class)
abstract class BasePressurePlateBlockMixin {
	@Inject(method = "affectNeighborsAfterRemoval", at = @At("HEAD"))
	private void rodbound$forgetLink(BlockState state, ServerLevel level, BlockPos pos, boolean movedByPiston, CallbackInfo ci) {
		ChamberLinks.plateRemoved(level, pos);
	}
}
