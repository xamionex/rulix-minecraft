package com.rulix.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.rulix.game.Characters;
import com.rulix.game.GameEvents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Items that players pick up. */
@Mixin(ItemEntity.class)
public abstract class ItemEntityMixin {
    @WrapOperation(method = "playerTouch", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;take(Lnet/minecraft/world/entity/Entity;I)V"))
    private void rulix$pickedUp(Player player, Entity entity, int count, Operation<Void> original, @Local(name = "item") Item item) {
        original.call(player, entity, count);
        // the stack can be empty by now, but it was this item
        GameEvents.pickedUp(player, Characters.name(BuiltInRegistries.ITEM, item), count);
    }
}
