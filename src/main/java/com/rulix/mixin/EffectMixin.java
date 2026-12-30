package com.rulix.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.effect.MobEffectInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Effects can be stronger than 256, which is where the game stops. Its own commands and potions still do. */
@Mixin(MobEffectInstance.class)
public abstract class EffectMixin {
    @WrapOperation(method = "<init>(Lnet/minecraft/core/Holder;IIZZZLnet/minecraft/world/effect/MobEffectInstance;)V", at = @At(value = "INVOKE", target = "Ljava/lang/Math;clamp(JII)I"))
    private int rulix$strength(long strength, int min, int max, Operation<Integer> original) { return strength > max ? (int) strength : original.call(strength, min, max); }
}
