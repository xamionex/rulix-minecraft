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
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Damage before and after it happens, healing, and jumping. */
@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {
    @Shadow protected float lastHurt;

    //? if >=1.21.2 {
    @WrapMethod(method = "hurtServer")
    private boolean rulix$hurt(ServerLevel level, DamageSource source, float amount, Operation<Boolean> original) {
        return GameEvents.hurt((LivingEntity) (Object) this, level, source, amount, rulix$counts(source, amount), a -> original.call(level, source, a));
    }
    //?} else {
    /*@WrapMethod(method = "hurt")
    private boolean rulix$hurt(DamageSource source, float amount, Operation<Boolean> original) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (!(self.level() instanceof ServerLevel level)) return original.call(source, amount);
        return GameEvents.hurt(self, level, source, amount, rulix$counts(source, amount), a -> original.call(source, a));
    }
    *///?}

    /** The same check that the game does later, or lava would start rules on every tick. Hits only count less in the first half of the cooldown. */
    @Unique
    private boolean rulix$counts(DamageSource source, float amount) {
        return ((LivingEntity) (Object) this).damageCooldownTime <= 10 || source.is(DamageTypeTags.BYPASSES_COOLDOWN) || amount > lastHurt;
    }

    @WrapMethod(method = "heal")
    private void rulix$heal(float amount, Operation<Void> original) { GameEvents.heal((LivingEntity) (Object) this, () -> original.call(amount)); }

    //? if >=26.4 {
    @WrapMethod(method = "healNaturally")
    private void rulix$healNaturally(float amount, Operation<Void> original) { GameEvents.heal((LivingEntity) (Object) this, () -> original.call(amount)); }
    //?}

    @Inject(method = "jumpFromGround", at = @At("HEAD"))
    private void rulix$jump(CallbackInfo ci) { GameEvents.jumped((LivingEntity) (Object) this); }
}
