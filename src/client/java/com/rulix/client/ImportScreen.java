package com.rulix.client;

import com.rulix.net.Payloads;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;
import java.util.stream.IntStream;

/** Brings over the rules of other worlds. */
public class ImportScreen extends Screen {
    private final Screen parent;
    private List<Payloads.Source> sources;
    private Payloads.ImportDone done;
    private int chosen;
    private boolean running;

    ImportScreen(Screen parent) {
        super(Component.translatable("rulix.import"));
        this.parent = parent;
        // or a rule that was just made here could come in twice
        ClientRules.saveAll();
        ClientPlayNetworking.send(new Payloads.FindImports());
    }

    void accept(List<Payloads.Source> found) {
        sources = found;
        chosen = 0;
        rebuildWidgets();
    }

    void accept(Payloads.ImportDone result) {
        done = result;
        running = false;
        rebuildWidgets();
    }

    private Payloads.Source source() { return sources == null || sources.isEmpty() ? null : sources.get(chosen); }

    @Override
    protected void init() {
        int x = width / 2 - 155, y = height / 2 - 50;
        if (source() == null || done != null) {
            addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose()).bounds(width / 2 - 100, height - 28, 200, 20).build());
            return;
        }
        CycleButton<Integer> world = addRenderableWidget(CycleButton.<Integer>builder(i -> Component.literal(sources.get(i).world() + (sources.get(i).current() ? " (this world)" : "")), chosen)
                .withValues(IntStream.range(0, sources.size()).boxed().toList())
                .create(x, y, 310, 20, Component.translatable("rulix.import.world"), (b, value) -> {
                    chosen = value;
                    rebuildWidgets();
                }));
        world.active = !running;
        Button start = addRenderableWidget(Button.builder(Component.translatable("rulix.import.start"), b -> {
            running = true;
            ClientPlayNetworking.send(new Payloads.RunImport(source().world()));
            rebuildWidgets();
        }).bounds(x, height - 28, 153, 20).build());
        start.active = !running && source().fresh() > 0;
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose()).bounds(x + 157, height - 28, 153, 20).build());
    }

    private Component text() {
        if (done != null) return done.rules() < 0 ? Component.translatable("rulix.import.failed") : Component.translatable("rulix.import.done", done.rules());
        if (sources == null) return Component.translatable("rulix.import.looking");
        if (sources.isEmpty()) return Component.translatable("rulix.import.none");
        if (running) return Component.translatable("rulix.import.running");
        return source().fresh() == 0 ? Component.translatable("rulix.import.nothing_new", source().rules()) : Component.translatable("rulix.import.count", source().rules(), source().fresh());
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor ctx) {
        super.extractRenderState(ctx);
        ctx.centeredText(font, title, width / 2, 14, 0xFFFFFFFF);
        int y = height / 2 - 14;
        for (FormattedCharSequence line : font.split(text(), 310)) {
            ctx.centeredText(font, line, width / 2, y, 0xFFCCCCCC);
            y += 11;
        }
    }

    @Override
    public void onClose() { minecraft.gui.setScreen(parent); }

    /** The host has to keep running to read the files. */
    @Override
    public boolean isPauseScreen() { return false; }
}
