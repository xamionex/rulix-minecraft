package com.rulix.net;

import com.rulix.RuleOption;
import com.rulix.Rulix;
import com.rulix.engine.Rule;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class Payloads {
    private Payloads() {}

    /** The longest rule, where every character can be up to 3 bytes, and some room for the rest. */
    public static final int MAX_BYTES = Rule.MAX_JSON * 3 + 1024;
    /** Nobody made this change, so everyone has to take it over. */
    public static final UUID SERVER = new UUID(0, 0);

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> id(String name) {
        return new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(Rulix.MOD_ID, name));
    }

    private static void write(RegistryFriendlyByteBuf buf, List<String> list) {
        buf.writeVarInt(list.size());
        list.forEach(buf::writeUtf);
    }

    private static List<String> read(RegistryFriendlyByteBuf buf) {
        List<String> list = new ArrayList<>();
        for (int i = buf.readVarInt(); i > 0; i--) list.add(buf.readUtf());
        return list;
    }

    /** Server -> client: the options of this world, and whether this player can change them. */
    public record Options(int[] values, boolean editable) implements CustomPacketPayload {
        public static final Type<Options> ID = id("options");
        public static final StreamCodec<RegistryFriendlyByteBuf, Options> CODEC = StreamCodec.ofMember(
                (p, buf) -> { buf.writeVarIntArray(p.values); buf.writeBoolean(p.editable); },
                buf -> new Options(buf.readVarIntArray(64), buf.readBoolean()));
        @Override public Type<? extends CustomPacketPayload> type() { return ID; }
    }

    /** Server -> client: a rule that is new or changed. @param by who changed it, because their game has it already */
    public record SyncRule(String json, UUID by) implements CustomPacketPayload {
        public static final Type<SyncRule> ID = id("sync_rule");
        public static final StreamCodec<RegistryFriendlyByteBuf, SyncRule> CODEC = StreamCodec.ofMember(
                (p, buf) -> { buf.writeUtf(p.json, Rule.MAX_JSON); buf.writeUUID(p.by); },
                buf -> new SyncRule(buf.readUtf(Rule.MAX_JSON), buf.readUUID()));
        @Override public Type<? extends CustomPacketPayload> type() { return ID; }
    }

    /** Server -> client: this rule is gone. */
    public record RemoveRule(String rule) implements CustomPacketPayload {
        public static final Type<RemoveRule> ID = id("remove_rule");
        public static final StreamCodec<RegistryFriendlyByteBuf, RemoveRule> CODEC = StreamCodec.ofMember((p, buf) -> buf.writeUtf(p.rule), buf -> new RemoveRule(buf.readUtf()));
        @Override public Type<? extends CustomPacketPayload> type() { return ID; }
    }

    /**
     * Server -> client: what the rules are doing, for players who have them open.
     * @param ran     id of the rule and path of the node, with a line break in between
     * @param errors  the same with the message at the end
     * @param stopped all rules that did too much, with the reason
     */
    public record Live(List<String> ran, List<String> errors, List<String> log, List<String> stopped) implements CustomPacketPayload {
        public static final Type<Live> ID = id("live");
        public static final StreamCodec<RegistryFriendlyByteBuf, Live> CODEC = StreamCodec.ofMember(
                (p, buf) -> { write(buf, p.ran); write(buf, p.errors); write(buf, p.log); write(buf, p.stopped); },
                buf -> new Live(read(buf), read(buf), read(buf), read(buf)));
        @Override public Type<? extends CustomPacketPayload> type() { return ID; }
    }

    /** Client -> server: a new rule or a new version of one. The server decides whether this player can do that. */
    public record SaveRule(String json) implements CustomPacketPayload {
        public static final Type<SaveRule> ID = id("save_rule");
        public static final StreamCodec<RegistryFriendlyByteBuf, SaveRule> CODEC = StreamCodec.ofMember((p, buf) -> buf.writeUtf(p.json, Rule.MAX_JSON), buf -> new SaveRule(buf.readUtf(Rule.MAX_JSON)));
        @Override public Type<? extends CustomPacketPayload> type() { return ID; }
    }

    /** Client -> server: delete this rule. */
    public record DeleteRule(String rule) implements CustomPacketPayload {
        public static final Type<DeleteRule> ID = id("delete_rule");
        public static final StreamCodec<RegistryFriendlyByteBuf, DeleteRule> CODEC = StreamCodec.ofMember((p, buf) -> buf.writeUtf(p.rule), buf -> new DeleteRule(buf.readUtf()));
        @Override public Type<? extends CustomPacketPayload> type() { return ID; }
    }

    /** Client -> server: run this starter now. */
    public record TestRule(String rule, String node) implements CustomPacketPayload {
        public static final Type<TestRule> ID = id("test_rule");
        public static final StreamCodec<RegistryFriendlyByteBuf, TestRule> CODEC = StreamCodec.ofMember(
                (p, buf) -> { buf.writeUtf(p.rule); buf.writeUtf(p.node); }, buf -> new TestRule(buf.readUtf(), buf.readUtf()));
        @Override public Type<? extends CustomPacketPayload> type() { return ID; }
    }

    /** Client -> server: I opened or closed the rules. */
    public record Watch(boolean open) implements CustomPacketPayload {
        public static final Type<Watch> ID = id("watch");
        public static final StreamCodec<RegistryFriendlyByteBuf, Watch> CODEC = StreamCodec.ofMember((p, buf) -> buf.writeBoolean(p.open), buf -> new Watch(buf.readBoolean()));
        @Override public Type<? extends CustomPacketPayload> type() { return ID; }
    }

    /** Client -> server: I pressed these keys, which some rule waits for. */
    public record KeyPressed(String keys) implements CustomPacketPayload {
        public static final Type<KeyPressed> ID = id("key_pressed");
        public static final StreamCodec<RegistryFriendlyByteBuf, KeyPressed> CODEC = StreamCodec.ofMember((p, buf) -> buf.writeUtf(p.keys, 200), buf -> new KeyPressed(buf.readUtf(200)));
        @Override public Type<? extends CustomPacketPayload> type() { return ID; }
    }

    /** Client -> server: change an option. Only works for the host and operators, like the two after it. */
    public record SetOption(RuleOption option, int value) implements CustomPacketPayload {
        public static final Type<SetOption> ID = id("set_option");
        public static final StreamCodec<RegistryFriendlyByteBuf, SetOption> CODEC = StreamCodec.ofMember(
                (p, buf) -> { buf.writeEnum(p.option); buf.writeVarInt(p.value); }, buf -> new SetOption(buf.readEnum(RuleOption.class), buf.readVarInt()));
        @Override public Type<? extends CustomPacketPayload> type() { return ID; }
    }

    /** Client -> server: which worlds have rules to bring over? */
    public record FindImports() implements CustomPacketPayload {
        public static final Type<FindImports> ID = id("find_imports");
        public static final StreamCodec<RegistryFriendlyByteBuf, FindImports> CODEC = StreamCodec.unit(new FindImports());
        @Override public Type<? extends CustomPacketPayload> type() { return ID; }
    }

    /** Client -> server: bring the rules of this world over. */
    public record RunImport(String world) implements CustomPacketPayload {
        public static final Type<RunImport> ID = id("run_import");
        public static final StreamCodec<RegistryFriendlyByteBuf, RunImport> CODEC = StreamCodec.ofMember((p, buf) -> buf.writeUtf(p.world), buf -> new RunImport(buf.readUtf()));
        @Override public Type<? extends CustomPacketPayload> type() { return ID; }
    }

    /**
     * A world with rules to bring over.
     * @param rules how many it has
     * @param fresh how many of them aren't here yet
     */
    public record Source(String world, boolean current, int rules, int fresh) {}

    /** Server -> client: the answer to FindImports. */
    public record Imports(List<Source> sources) implements CustomPacketPayload {
        public static final Type<Imports> ID = id("imports");
        public static final StreamCodec<RegistryFriendlyByteBuf, Imports> CODEC = StreamCodec.ofMember(
                (p, buf) -> {
                    buf.writeVarInt(p.sources.size());
                    for (Source s : p.sources) { buf.writeUtf(s.world); buf.writeBoolean(s.current); buf.writeVarInt(s.rules); buf.writeVarInt(s.fresh); }
                },
                buf -> {
                    List<Source> sources = new ArrayList<>();
                    for (int i = buf.readVarInt(); i > 0; i--) sources.add(new Source(buf.readUtf(), buf.readBoolean(), buf.readVarInt(), buf.readVarInt()));
                    return new Imports(sources);
                });
        @Override public Type<? extends CustomPacketPayload> type() { return ID; }
    }

    /** Server -> client: how many rules came over, or -1 if it didn't work. */
    public record ImportDone(int rules) implements CustomPacketPayload {
        public static final Type<ImportDone> ID = id("import_done");
        public static final StreamCodec<RegistryFriendlyByteBuf, ImportDone> CODEC = StreamCodec.ofMember((p, buf) -> buf.writeInt(p.rules), buf -> new ImportDone(buf.readInt()));
        @Override public Type<? extends CustomPacketPayload> type() { return ID; }
    }
}
