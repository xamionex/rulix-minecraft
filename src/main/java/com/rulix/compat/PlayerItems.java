package com.rulix.compat;

import com.rulix.mixin.EquipmentAccessor;
import com.rulix.mixin.InventoryAccessor;
import net.minecraft.core.NonNullList;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;

/** Everything a player has. It can be in the inventories of several players at once, and then they have the very same items. */
public final class PlayerItems {
    /** Everything apart from the slots of the inventory itself. */
    //? if >=1.21.5 {
    public static final List<EquipmentSlot> WORN = Arrays.stream(EquipmentSlot.values()).filter(slot -> slot != EquipmentSlot.MAINHAND).toList();
    //?} else {
    /*public static final List<EquipmentSlot> WORN = List.of(EquipmentSlot.OFFHAND, EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD);
    *///?}

    public final NonNullList<ItemStack> items;
    //? if >=1.21.5 {
    private final EnumMap<EquipmentSlot, ItemStack> worn;

    public PlayerItems() { this(NonNullList.withSize(Inventory.INVENTORY_SIZE, ItemStack.EMPTY), new EnumMap<>(EquipmentSlot.class)); }

    private PlayerItems(NonNullList<ItemStack> items, EnumMap<EquipmentSlot, ItemStack> worn) {
        this.items = items;
        this.worn = worn;
    }

    private static EquipmentAccessor equipment(Inventory inventory) { return (EquipmentAccessor) ((InventoryAccessor) inventory).rulix$equipment(); }

    public static PlayerItems of(Inventory inventory) { return new PlayerItems(((InventoryAccessor) inventory).rulix$items(), equipment(inventory).rulix$items()); }

    public ItemStack worn(EquipmentSlot slot) { return worn.getOrDefault(slot, ItemStack.EMPTY); }

    public void wear(EquipmentSlot slot, ItemStack stack) { worn.put(slot, stack); }

    public boolean isIn(Inventory inventory) { return ((InventoryAccessor) inventory).rulix$items() == items && equipment(inventory).rulix$items() == worn; }

    public void putInto(Inventory inventory) {
        ((InventoryAccessor) inventory).rulix$setItems(items);
        equipment(inventory).rulix$setItems(worn);
    }
    //?} else {
    /*private final NonNullList<ItemStack> armor, offhand;

    public PlayerItems() { this(NonNullList.withSize(Inventory.INVENTORY_SIZE, ItemStack.EMPTY), NonNullList.withSize(4, ItemStack.EMPTY), NonNullList.withSize(1, ItemStack.EMPTY)); }

    private PlayerItems(NonNullList<ItemStack> items, NonNullList<ItemStack> armor, NonNullList<ItemStack> offhand) {
        this.items = items;
        this.armor = armor;
        this.offhand = offhand;
    }

    public static PlayerItems of(Inventory inventory) { return new PlayerItems(inventory.items, inventory.armor, inventory.offhand); }

    private NonNullList<ItemStack> list(EquipmentSlot slot) { return slot == EquipmentSlot.OFFHAND ? offhand : armor; }

    private static int index(EquipmentSlot slot) { return slot == EquipmentSlot.OFFHAND ? 0 : slot.getIndex(); }

    public ItemStack worn(EquipmentSlot slot) { return list(slot).get(index(slot)); }

    public void wear(EquipmentSlot slot, ItemStack stack) { if (WORN.contains(slot)) list(slot).set(index(slot), stack); }

    public boolean isIn(Inventory inventory) { return inventory.items == items && inventory.armor == armor && inventory.offhand == offhand; }

    public void putInto(Inventory inventory) {
        ((InventoryAccessor) inventory).rulix$setItems(items);
        EquipmentAccessor worn = (EquipmentAccessor) inventory;
        worn.rulix$setArmor(armor);
        worn.rulix$setOffhand(offhand);
        // the game goes through this list for most things
        worn.rulix$setCompartments(List.of(items, armor, offhand));
    }
    *///?}

    public PlayerItems copy() {
        PlayerItems copy = new PlayerItems();
        for (int i = 0; i < items.size(); i++) copy.items.set(i, items.get(i).copy());
        for (EquipmentSlot slot : WORN) if (!worn(slot).isEmpty()) copy.wear(slot, worn(slot).copy());
        return copy;
    }
}
