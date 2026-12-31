package com.rulix.mixin;

import net.minecraft.core.NonNullList;
import net.minecraft.world.entity.EntityEquipment;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/** So that several players can have the very same items. */
@Mixin(Inventory.class)
public interface InventoryAccessor {
    @Accessor("items")
    NonNullList<ItemStack> rulix$items();

    @Mutable
    @Accessor("items")
    void rulix$setItems(NonNullList<ItemStack> items);

    @Accessor("equipment")
    EntityEquipment rulix$equipment();
}
