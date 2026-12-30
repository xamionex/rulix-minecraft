package com.rulix.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.rulix.game.GameEvents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Damage before and after it happens, healing, and jumping. */
@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {
    @Shadow protected float lastHurt;
    @Shadow public int damageCooldownTime;

    @WrapMethod(method = "hurtServer")
    private boolean rulix$hurt(ServerLevel level, DamageSource source, float amount, Operation<Boolean> original) {
        // the same check that the game does later, or lava would start rules on every tick
        boolean counts = damageCooldownTime <= 0 || source.is(DamageTypeTags.BYPASSES_COOLDOWN) || amount > lastHurt;
        return GameEvents.hurt((LivingEntity) (Object) this, level, source, amount, counts, a -> original.call(level, source, a));
    }

    @WrapMethod(method = "heal")
    private void rulix$heal(float amount, Operation<Void> original) { GameEvents.heal((LivingEntity) (Object) this, () -> original.call(amount)); }

    @WrapMethod(method = "healNaturally")
    private void rulix$healNaturally(float amount, Operation<Void> original) { GameEvents.heal((LivingEntity) (Object) this, () -> original.call(amount)); }

    @Inject(method = "jumpFromGround", at = @At("HEAD"))
    private void rulix$jump(CallbackInfo ci) { GameEvents.jumped((LivingEntity) (Object) this); }
}
