package com.rulix.client.mixin;

import com.rulix.client.KeyWatcher;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keys that rules wait for. They still do what they normally do. */
@Mixin(KeyboardHandler.class)
public abstract class KeyboardHandlerMixin {
    @Inject(method = "keyPress", at = @At("HEAD"))
    //? if >=1.21.9 {
    private void rulix$key(long window, int action, KeyEvent event, CallbackInfo ci) { KeyWatcher.onKey(action, event); }
    //?} else {
    /*private void rulix$key(long window, int key, int scancode, int action, int modifiers, CallbackInfo ci) { KeyWatcher.onKey(action, new KeyEvent(key, scancode, modifiers)); }
    *///?}
}
