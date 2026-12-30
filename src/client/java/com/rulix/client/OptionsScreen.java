package com.rulix.client;

import com.rulix.RuleOption;
import com.rulix.client.style.StyleScreen;
import com.rulix.client.style.Tutorial;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.network.chat.Component;

import java.util.List;

/** The options of this player, and below them the ones of the world. Everyone can look at those, but only the host and operators can change them. */
public class OptionsScreen extends OptionsSubScreen {
    public OptionsScreen(Screen parent) { super(parent, Minecraft.getInstance().options, text("title")); }

    private static Component text(String id) { return Component.translatable("options.rulix." + id); }

    private void add(AbstractWidget widget, String id, boolean active) {
        widget.setTooltip(Tooltip.create(text(id + ".description")));
        widget.active = active;
        list.addBig(widget);
    }

    @Override
    protected void addOptions() {
        list.addHeader(text("personal"));
        list.addSmall(StyleScreen.styleButton(150), StyleScreen.themeButton(150));
        Button setup = Button.builder(text("setup"), b -> minecraft.gui.setScreen(SetupScreen.create(new OptionsScreen(lastScreen)))).width(150).tooltip(Tooltip.create(text("setup.description"))).build();
        list.addSmall(setup, Tutorial.againButton(150, PersonalOptions.tutorialDone, () -> {
            PersonalOptions.tutorialDone = false;
            PersonalOptions.save();
        }));

        boolean active = ClientOptions.isActive(), host = ClientOptions.isHost();
        list.addHeader(text(host ? "everyone" : active ? "host_only" : "no_world"));
        if (!active) return;
        RuleOption on = RuleOption.RULES_ON, others = RuleOption.OTHERS_CAN_EDIT;
        add(CycleButton.onOffBuilder(ClientOptions.is(on)).create(0, 0, 310, 20, text(on.id()), (b, v) -> ClientOptions.change(on, v ? 1 : 0)), on.id(), host && ClientOptions.isKnown(on));
        add(CycleButton.<Integer>builder(v -> text(others.id() + "." + v), ClientOptions.get(others)).withValues(List.of(RuleOption.NONE, RuleOption.THEIR_OWN, RuleOption.ALL))
                .create(0, 0, 310, 20, text(others.id()), (b, v) -> ClientOptions.change(others, v)), others.id(), host && ClientOptions.isKnown(others));
        add(Button.builder(Component.translatable("rulix.import"), b -> minecraft.gui.setScreen(new ImportScreen(new OptionsScreen(lastScreen)))).width(310).build(), "import", host);
    }
}
