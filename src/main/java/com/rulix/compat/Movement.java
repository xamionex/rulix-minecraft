package com.rulix.compat;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** How far players came in the last tick. They move themselves, so the server only knows it from them. */
public interface Movement {
    /** How many ticks a player can be quiet before they count as standing. Their ticks don't come in evenly. */
    int PATIENCE = 2;

    /** Since they last said that they moved. */
    int rulix$ticksSince();

    static Vec3 of(ServerPlayer player) {
        // before 1.21.2, the game keeps the last one when they stop
        //? if <1.21.2
        /*if (player.getVehicle() == null && ((Movement) player).rulix$ticksSince() > PATIENCE) return Vec3.ZERO;*/
        return player.getKnownMovement();
    }
}
