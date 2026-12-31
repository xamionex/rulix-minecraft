package com.rulix.game;

import com.mojang.serialization.DynamicOps;
import com.rulix.Rulix;
import com.rulix.mixin.EquipmentAccessor;
import com.rulix.mixin.InventoryAccessor;
import net.minecraft.core.NonNullList;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Prediction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;

/**
 * What players can share, and the chain between them.
 * Sharing goes on for a moment after a rule asked for it, so it ends by itself when the rule is turned off or deleted.
 */
public final class Together {
    /** How long sharing goes on, in ticks. */
    private static final int LASTS = 60;
    /** From how many blocks over its length on a chain teleports instead of pulling. */
    private static final double TOO_FAR = 32;

    private final MinecraftServer server;
    private final Path file;

    /** All players have these same objects in their inventory, so nothing can be in it twice. Null while nobody shares. */
    private NonNullList<ItemStack> items;
    private EnumMap<EquipmentSlot, ItemStack> worn;
    /** Everyone who has put their own items in. What they come back with is only an old copy. */
    private final Set<UUID> members = new HashSet<>();
    private int inventoryLeft;

    private int foodLeft, food;
    private float saturation;
    /** The numbers of the players whose food was the shared one on the last tick. */
    private final Set<Integer> fed = new HashSet<>();

    public Together(MinecraftServer server, Path file) {
        this.server = server;
        this.file = file;
        load();
    }

    public void tick() {
        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        // rules may not run without players, and that shouldn't end anything
        if (players.isEmpty()) return;
        if (items != null && --inventoryLeft < 0) stopInventory();
        if (foodLeft > 0) {
            foodLeft--;
            shareFoodNow(players);
        } else fed.clear();
    }

    // ------------------------------------------------------------------ inventory

    void shareInventory() {
        inventoryLeft = LASTS;
        if (items == null) start();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) join(p);
    }

    private void start() {
        items = NonNullList.withSize(Inventory.INVENTORY_SIZE, ItemStack.EMPTY);
        worn = new EnumMap<>(EquipmentSlot.class);
        members.clear();
    }

    /** Also right after someone joined or respawned, before they can do anything with their own items. */
    public void join(ServerPlayer player) {
        if (items == null || !player.isAlive()) return;
        Inventory inventory = player.getInventory();
        InventoryAccessor access = (InventoryAccessor) inventory;
        EquipmentAccessor equipment = (EquipmentAccessor) access.rulix$equipment();
        if (access.rulix$items() == items && equipment.rulix$items() == worn) return;
        NonNullList<ItemStack> own = access.rulix$items();
        EnumMap<EquipmentSlot, ItemStack> ownWorn = equipment.rulix$items();
        access.rulix$setItems(items);
        equipment.rulix$setItems(worn);
        if (!members.add(player.getUUID())) return;
        List<ItemStack> more = new ArrayList<>();
        ownWorn.forEach((slot, stack) -> {
            if (worn.getOrDefault(slot, ItemStack.EMPTY).isEmpty()) worn.put(slot, stack);
            else more.add(stack);
        });
        for (int i = 0; i < own.size(); i++) {
            if (items.get(i).isEmpty()) items.set(i, own.get(i));
            else more.add(own.get(i));
        }
        for (ItemStack stack : more) if (!stack.isEmpty() && !inventory.add(stack) && !stack.isEmpty()) player.drop(stack, false, Prediction.SERVER_ONLY);
    }

    /** Everyone keeps what's in it. */
    private void stopInventory() {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            InventoryAccessor access = (InventoryAccessor) p.getInventory();
            if (access.rulix$items() != items) continue;
            NonNullList<ItemStack> copy = NonNullList.withSize(items.size(), ItemStack.EMPTY);
            for (int i = 0; i < copy.size(); i++) copy.set(i, items.get(i).copy());
            EnumMap<EquipmentSlot, ItemStack> copyWorn = new EnumMap<>(EquipmentSlot.class);
            worn.forEach((slot, stack) -> copyWorn.put(slot, stack.copy()));
            access.rulix$setItems(copy);
            ((EquipmentAccessor) access.rulix$equipment()).rulix$setItems(copyWorn);
        }
        items = null;
        worn = null;
        members.clear();
        save();
    }

    // ------------------------------------------------------------------ saving, because players who left have an old copy

    private DynamicOps<Tag> ops() { return server.registryAccess().createSerializationContext(NbtOps.INSTANCE); }

    public void save() {
        try {
            if (items == null) {
                Files.deleteIfExists(file);
                return;
            }
            CompoundTag root = new CompoundTag(), slots = new CompoundTag(), equipment = new CompoundTag(), players = new CompoundTag();
            for (int i = 0; i < items.size(); i++) if (!items.get(i).isEmpty()) slots.put(String.valueOf(i), ItemStack.CODEC.encodeStart(ops(), items.get(i)).getOrThrow());
            for (var e : worn.entrySet()) if (!e.getValue().isEmpty()) equipment.put(e.getKey().getName(), ItemStack.CODEC.encodeStart(ops(), e.getValue()).getOrThrow());
            for (UUID id : members) players.putBoolean(id.toString(), true);
            root.put("items", slots);
            root.put("equipment", equipment);
            root.put("players", players);
            Files.createDirectories(file.getParent());
            Path fresh = file.resolveSibling(file.getFileName() + ".new");
            NbtIo.writeCompressed(root, fresh);
            Files.move(fresh, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException e) {
            Rulix.LOGGER.error("Could not save the shared inventory", e);
        }
    }

    private void load() {
        if (!Files.isRegularFile(file)) return;
        try {
            CompoundTag root = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
            start();
            CompoundTag slots = root.getCompoundOrEmpty("items"), equipment = root.getCompoundOrEmpty("equipment");
            for (String slot : slots.keySet()) items.set(Integer.parseInt(slot), ItemStack.CODEC.parse(ops(), slots.get(slot)).getOrThrow());
            for (String slot : equipment.keySet()) worn.put(EquipmentSlot.byName(slot), ItemStack.CODEC.parse(ops(), equipment.get(slot)).getOrThrow());
            for (String id : root.getCompoundOrEmpty("players").keySet()) members.add(UUID.fromString(id));
            inventoryLeft = LASTS;
        } catch (IOException | RuntimeException e) {
            // everyone still has the copy from when they left
            Rulix.LOGGER.error("Could not read the shared inventory", e);
            items = null;
            worn = null;
            members.clear();
            try {
                Files.move(file, file.resolveSibling(file.getFileName() + ".broken"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ex) {
                Rulix.LOGGER.error("Could not keep a copy of it", ex);
            }
        }
    }

    // ------------------------------------------------------------------ food

    void shareFood() { foodLeft = LASTS; }

    /** What everyone has eaten or used since the last tick counts for all. */
    private void shareFoodNow(List<ServerPlayer> all) {
        List<ServerPlayer> players = all.stream().filter(LivingEntity::isAlive).toList();
        if (players.isEmpty()) return;
        fed.retainAll(players.stream().map(Entity::getId).toList());
        if (fed.isEmpty()) {
            food = (int) Math.round(players.stream().mapToInt(p -> p.getFoodData().getFoodLevel()).average().orElse(20));
            saturation = (float) players.stream().mapToDouble(p -> p.getFoodData().getSaturationLevel()).average().orElse(5);
        } else {
            int before = food;
            float saturationBefore = saturation;
            for (ServerPlayer p : players) {
                if (!fed.contains(p.getId())) continue;
                food += p.getFoodData().getFoodLevel() - before;
                saturation += p.getFoodData().getSaturationLevel() - saturationBefore;
            }
        }
        food = Math.clamp(food, 0, 20);
        saturation = Math.clamp(saturation, 0, food);
        for (ServerPlayer p : players) {
            FoodData data = p.getFoodData();
            data.setFoodLevel(food);
            data.setSaturation(saturation);
            fed.add(p.getId());
        }
    }

    // ------------------------------------------------------------------ chain

    void chain(List<LivingEntity> links, double length, boolean visible) {
        for (int i = 1; i < links.size(); i++) chain(links.get(i - 1), links.get(i), length, visible);
    }

    private void chain(LivingEntity a, LivingEntity b, double length, boolean visible) {
        if (a == b || a.level() != b.level() || a.isSpectator() || b.isSpectator()) return;
        Vec3 way = b.position().subtract(a.position());
        double distance = way.length(), over = distance - length;
        if (over > TOO_FAR) {
            // whoever is newer has just joined or respawned
            LivingEntity from = a.tickCount < b.tickCount ? a : b, to = from == a ? b : a;
            from.stopRiding();
            from.teleportTo((ServerLevel) to.level(), to.getX(), to.getY(), to.getZ(), Set.of(), from.getYRot(), from.getXRot(), true);
            from.resetFallDistance();
            return;
        }
        if (over > 0) {
            Vec3 direction = way.scale(1 / distance);
            pull(a, b, direction, over);
            pull(b, a, direction.scale(-1), over);
        }
        if (visible && server.getTickCount() % 4 == 0) draw(a, b, distance, length);
    }

    /** @param direction to the other one */
    private static void pull(LivingEntity who, LivingEntity other, Vec3 direction, double over) {
        if (who.isPassenger()) who.stopRiding();
        boolean ground = who.onGround();
        // someone on the ground can hold someone who hangs down, and completely while sneaking
        double weight = !ground || other.onGround() ? 1 : who.isShiftKeyDown() ? 0 : 0.3;
        Vec3 now = who.getDeltaMovement();
        if (who instanceof ServerPlayer p) {
            // players move themselves, and this is how far they came. The rest is what their game does with that until the next tick
            Vec3 moved = p.getKnownMovement();
            double drag = ground ? 0.546 : 0.91;
            now = new Vec3(moved.x * drag, ground || p.getAbilities().flying ? moved.y : (moved.y - 0.08) * 0.98, moved.z * drag);
        }
        double away = Math.min(0, now.dot(direction));
        Vec3 next = now.add(direction.scale(Math.min(over * 0.2, 0.8) * weight - away));
        who.setDeltaMovement(next);
        who.needsSync = true;
        if (!ground && next.y > -0.3) who.resetFallDistance();
        if (who instanceof ServerPlayer p) p.connection.send(new ClientboundSetEntityMotionPacket(p));
    }

    private static void draw(LivingEntity a, LivingEntity b, double distance, double length) {
        Vec3 from = a.position().add(0, a.getBbHeight() * 0.5, 0), way = b.position().add(0, b.getBbHeight() * 0.5, 0).subtract(from);
        int points = Math.clamp((int) (distance / 0.25), 1, 160);
        double loose = Math.clamp((length - distance) * 0.2, 0, 1);
        DustParticleOptions link = new DustParticleOptions(0xD8D8E0, 1);
        for (int i = 1; i < points; i++) {
            double part = (double) i / points;
            Vec3 at = from.add(way.scale(part));
            ((ServerLevel) a.level()).sendParticles(link, at.x, at.y - Math.sin(part * Math.PI) * loose, at.z, 1, 0, 0, 0, 0);
        }
    }
}
