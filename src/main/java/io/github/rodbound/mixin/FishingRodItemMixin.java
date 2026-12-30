package io.github.rodbound.mixin;

import io.github.rodbound.ChamberLinks;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.FishingRodItem;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(FishingRodItem.class)
abstract class FishingRodItemMixin {
	@Inject(method = "use", at = @At("HEAD"), cancellable = true)
	private void rodbound$beforeUse(Level level, Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
		if (level instanceof ServerLevel serverLevel && player instanceof ServerPlayer serverPlayer
				&& ChamberLinks.beforeUse(serverLevel, serverPlayer, player.getItemInHand(hand)) == ChamberLinks.RodUse.HANDLED) {
			cir.setReturnValue(InteractionResult.SUCCESS);
		}
	}

	@Inject(method = "use", at = @At("RETURN"))
	private void rodbound$afterUse(Level level, Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
		if (level instanceof ServerLevel serverLevel && player instanceof ServerPlayer serverPlayer) {
			ChamberLinks.afterUse(serverLevel, serverPlayer, player.getItemInHand(hand));
		}
	}
}
