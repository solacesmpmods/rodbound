package io.github.rodbound.mixin;

import io.github.rodbound.ChamberLinks;
import io.github.rodbound.RodHook;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.projectile.FishingHook;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FishingHook.class)
abstract class FishingHookMixin implements RodHook {
	@Shadow
	private int life;

	@Unique
	private @Nullable Cast rodbound$cast;
	@Unique
	private @Nullable UUID rodbound$link;

	@Inject(method = "tick", at = @At("HEAD"))
	private void rodbound$dontTimeOutWhileHolding(CallbackInfo ci) {
		FishingHook self = (FishingHook) (Object) this;
		if (rodbound$link != null && self.level() instanceof ServerLevel level && ChamberLinks.isHolding(level, self)) {
			life = 0;
		}
	}

	@Inject(method = "tick", at = @At("RETURN"))
	private void rodbound$linkOnLanding(CallbackInfo ci) {
		FishingHook self = (FishingHook) (Object) this;
		if (self.level() instanceof ServerLevel level) {
			ChamberLinks.bobberTicked(level, self);
		}
	}

	@Override
	public @Nullable Cast rodbound$cast() {
		return rodbound$cast;
	}

	@Override
	public void rodbound$setCast(Cast cast) {
		rodbound$cast = cast;
	}

	@Override
	public @Nullable UUID rodbound$link() {
		return rodbound$link;
	}

	@Override
	public void rodbound$setLink(UUID link) {
		rodbound$link = link;
	}
}
