package com.rulix.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.serialization.Codec;
import net.minecraft.util.ExtraCodecs;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Strong effects are also saved. Without the mod the game still reads them, but they get weaker. */
@Mixin(targets = "net.minecraft.world.effect.MobEffectInstance$Details")
public abstract class EffectDetailsMixin {
    @ModifyExpressionValue(method = /*? if >=26.1 {*/"lambda$static$1"/*?} else {*//*"method_56672"*//*?}*/, at = @At(value = "FIELD", target = "Lnet/minecraft/util/ExtraCodecs;UNSIGNED_BYTE:Lcom/mojang/serialization/Codec;"))
    private static Codec<Integer> rulix$strength(Codec<Integer> original) { return ExtraCodecs.NON_NEGATIVE_INT; }
}
