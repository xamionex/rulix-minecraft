package com.rulix.client.mixin;

import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.MultilineTextField;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** To know where the cursor is in a large text box, and to write there. */
@Mixin(MultiLineEditBox.class)
public interface TextAreaAccessor {
    @Accessor("textField")
    MultilineTextField rulix$text();
}
