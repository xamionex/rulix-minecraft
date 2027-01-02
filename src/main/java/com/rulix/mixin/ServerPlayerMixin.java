package com.rulix.mixin;

import com.rulix.compat.Movement;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** When players moved, see Movement. */
@Mixin(ServerPlayer.class)
public abstract class ServerPlayerMixin implements Movement {
    @Unique private int rulix$movedAt;

    @Inject(method = "setKnownMovement", at = @At("HEAD"))
    private void rulix$moved(Vec3 movement, CallbackInfo ci) { rulix$movedAt = ((ServerPlayer) (Object) this).tickCount; }

    @Override
    public int rulix$ticksSince() { return ((ServerPlayer) (Object) this).tickCount - rulix$movedAt; }
}
