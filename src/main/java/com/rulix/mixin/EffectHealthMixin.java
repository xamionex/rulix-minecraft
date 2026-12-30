package com.rulix.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Instant health and damage double with every level, until the number is too big and they do nothing. */
@Mixin(targets = "net.minecraft.world.effect.HealOrHarmMobEffect")
public abstract class EffectHealthMixin {
    @ModifyVariable(method = {"applyEffectTick", "applyInstantaneousEffect"}, at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private int rulix$strength(int strength) { return Math.min(strength, 28); }
}
