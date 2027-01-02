package com.rulix.mixin;

import net.minecraft.core.NonNullList;
//? if >=1.21.5 {
import net.minecraft.world.entity.EntityEquipment;
import net.minecraft.world.entity.EquipmentSlot;
//?} else
/*import net.minecraft.world.entity.player.Inventory;*/
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.EnumMap;
import java.util.List;

/** The same for armor and the second hand. */
//? if >=1.21.5 {
@Mixin(EntityEquipment.class)
public interface EquipmentAccessor {
    @Accessor("items")
    EnumMap<EquipmentSlot, ItemStack> rulix$items();

    @Mutable
    @Accessor("items")
    void rulix$setItems(EnumMap<EquipmentSlot, ItemStack> items);
}
//?} else {
/*@Mixin(Inventory.class)
public interface EquipmentAccessor {
    @Mutable
    @Accessor("armor")
    void rulix$setArmor(NonNullList<ItemStack> items);

    @Mutable
    @Accessor("offhand")
    void rulix$setOffhand(NonNullList<ItemStack> items);

    @Mutable
    @Accessor("compartments")
    void rulix$setCompartments(List<NonNullList<ItemStack>> lists);
}
*///?}
