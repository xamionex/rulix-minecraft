package com.rulix.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** These work more often the stronger they are. From 32 on the game starts over with the slowest, which would make stronger ones weaker. */
@Mixin(targets = {"net.minecraft.world.effect.RegenerationMobEffect", "net.minecraft.world.effect.PoisonMobEffect", "net.minecraft.world.effect.WitherMobEffect"})
public abstract class EffectSpeedMixin {
    @ModifyVariable(method = "shouldApplyEffectTickThisTick", at = @At("HEAD"), argsOnly = true, ordinal = 1)
    private int rulix$strength(int strength) { return Math.min(strength, 31); }
}
