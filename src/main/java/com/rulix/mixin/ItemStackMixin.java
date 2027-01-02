package com.rulix.mixin;

import com.rulix.game.GameEvents;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
//? if <1.21.5
/*import net.minecraft.world.level.Level;*/
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Items that players craft. */
@Mixin(ItemStack.class)
public abstract class ItemStackMixin {
    @Inject(method = "onCraftedBy", at = @At("HEAD"))
    private void rulix$crafted(/*? if <1.21.5 {*//*Level level, *//*?}*/Player player, int amount, CallbackInfo ci) { GameEvents.crafted(player, (ItemStack) (Object) this, amount); }
}
