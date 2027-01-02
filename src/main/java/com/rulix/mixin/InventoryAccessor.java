package com.rulix.mixin;

import net.minecraft.core.NonNullList;
//? if >=1.21.5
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

    //? if >=1.21.5 {
    @Accessor("equipment")
    EntityEquipment rulix$equipment();
    //?}
}
