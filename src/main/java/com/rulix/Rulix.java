package com.rulix;

import net.minecraft.commands.arguments.IntegerArgument;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.rulix.game.GameEvents;
import com.rulix.net.Payloads;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Rulix implements ModInitializer {
    public static final String MOD_ID = "rulix";
    public static final Logger LOGGER = LoggerFactory.getLogger("Rulix");

    private static RuleServer ruleServer;

    /** @return null while no world is open */
    public static RuleServer server() { return ruleServer; }

    private interface Handler<T> { void handle(RuleServer server, ServerPlayer player, T payload); }

    private static <T extends CustomPacketPayload> void receive(CustomPacketPayload.Type<T> type, Handler<T> handler) {
        ServerPlayNetworking.registerGlobalReceiver(type, (payload, ctx) -> {
            if (ruleServer != null) handler.handle(ruleServer, ctx.player(), payload);
        });
    }

    @Override
    public void onInitialize() {
        var toClient = PayloadTypeRegistry.clientboundPlay();
        toClient.register(Payloads.Options.ID, Payloads.Options.CODEC);
        toClient.registerLarge(Payloads.SyncRule.ID, Payloads.SyncRule.CODEC, Payloads.MAX_BYTES);
        toClient.register(Payloads.RemoveRule.ID, Payloads.RemoveRule.CODEC);
        toClient.registerLarge(Payloads.Live.ID, Payloads.Live.CODEC, Payloads.MAX_BYTES);
        toClient.register(Payloads.Imports.ID, Payloads.Imports.CODEC);
        toClient.register(Payloads.ImportDone.ID, Payloads.ImportDone.CODEC);
        var toServer = PayloadTypeRegistry.serverboundPlay();
        toServer.registerLarge(Payloads.SaveRule.ID, Payloads.SaveRule.CODEC, Payloads.MAX_BYTES);
        toServer.register(Payloads.DeleteRule.ID, Payloads.DeleteRule.CODEC);
        toServer.register(Payloads.TestRule.ID, Payloads.TestRule.CODEC);
        toServer.register(Payloads.Watch.ID, Payloads.Watch.CODEC);
        toServer.register(Payloads.KeyPressed.ID, Payloads.KeyPressed.CODEC);
        toServer.register(Payloads.SetOption.ID, Payloads.SetOption.CODEC);
        toServer.register(Payloads.FindImports.ID, Payloads.FindImports.CODEC);
        toServer.register(Payloads.RunImport.ID, Payloads.RunImport.CODEC);

        ServerLifecycleEvents.SERVER_STARTED.register(server -> ruleServer = new RuleServer(server));
        ServerLifecycleEvents.AFTER_SAVE.register((server, flush, force) -> {
            if (ruleServer != null) ruleServer.together().save();
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (ruleServer != null) ruleServer.together().save();
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> ruleServer = null);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (ruleServer != null) ruleServer.onJoin(handler.getPlayer());
        });
        // this one comes in on a network thread
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> server.execute(() -> {
            if (ruleServer != null) ruleServer.onLeave(handler.getPlayer());
        }));
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (ruleServer != null) ruleServer.tick();
        });
        GameEvents.register();

        receive(Payloads.SaveRule.ID, (server, player, p) -> server.onSave(player, p.json()));
        receive(Payloads.DeleteRule.ID, (server, player, p) -> server.onDelete(player, p.rule()));
        receive(Payloads.TestRule.ID, (server, player, p) -> server.onTest(player, p.rule(), p.node()));
        receive(Payloads.Watch.ID, (server, player, p) -> server.onWatch(player, p.open()));
        receive(Payloads.KeyPressed.ID, (server, player, p) -> GameEvents.key(player, p.keys()));
        receive(Payloads.SetOption.ID, (server, player, p) -> {
            if (server.isHost(player)) server.setOption(p.option(), p.value());
        });
        receive(Payloads.FindImports.ID, (server, player, p) -> server.onFindImports(player));
        receive(Payloads.RunImport.ID, (server, player, p) -> server.onImport(player, p.world()));

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, env) -> dispatcher.register(command()));
    }

    /** /rulix shows how many rules there are, /rulix option shows or changes an option. */
    private static LiteralArgumentBuilder<CommandSourceStack> command() {
        var option = Commands.literal("option");
        for (RuleOption o : RuleOption.values()) {
            option.then(Commands.literal(o.id()).executes(ctx -> {
                if (ruleServer == null) return 0;
                int value = ruleServer.get(o);
                ctx.getSource().sendSuccess(() -> Component.literal(o.id() + " is " + value), false);
                return value;
            }).then(Commands.argument("value", IntegerArgument.integer(0, o.max)).executes(ctx -> {
                if (ruleServer == null) return 0;
                // not in requires(), which can't check for the host of a world without cheats
                ServerPlayer player = ctx.getSource().getPlayer();
                if (player != null ? !ruleServer.isHost(player) : !ctx.getSource().permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) {
                    ctx.getSource().sendFailure(Component.literal("Only the host and operators can change these."));
                    return 0;
                }
                int value = IntegerArgument.getInteger(ctx, "value");
                ruleServer.setOption(o, value);
                ctx.getSource().sendSuccess(() -> Component.literal(o.id() + " is now " + value), true);
                return 1;
            })));
        }
        return Commands.literal("rulix").executes(ctx -> {
            if (ruleServer == null) return 0;
            int n = ruleServer.rules().size();
            ctx.getSource().sendSuccess(() -> Component.literal("This world has " + n + " rules."), false);
            return n;
        }).then(option);
    }
}
