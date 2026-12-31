package com.rulix.mixin;

import net.minecraft.world.entity.EntityEquipment;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.EnumMap;

/** The same for armor and the second hand. */
@Mixin(EntityEquipment.class)
public interface EquipmentAccessor {
    @Accessor("items")
    EnumMap<EquipmentSlot, ItemStack> rulix$items();

    @Mutable
    @Accessor("items")
    void rulix$setItems(EnumMap<EquipmentSlot, ItemStack> items);
}
