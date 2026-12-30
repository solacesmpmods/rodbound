package io.github.rodbound.mixin;

import io.github.rodbound.Combat;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.UseCooldown;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The combat cooldown group on pearl-chamber rods exists only to show the combat cooldown. Using such a rod
 * must not start a cooldown of its own (which would also replace the combat one being shown).
 */
@Mixin(UseCooldown.class)
abstract class UseCooldownMixin {
	@Inject(method = "apply", at = @At("HEAD"), cancellable = true)
	private void rodbound$onlyCombatSetsIt(ItemStack stack, LivingEntity user, CallbackInfo ci) {
		if (Combat.COMPONENT.equals(this)) {
			ci.cancel();
		}
	}
}
