package com.rulix.engine;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** A rule of a world. */
public final class Rule {
    /** The longest one in characters, for the network. */
    public static final int MAX_JSON = 200_000;
    public static final int MAX_NAME = 60;

    public final String id;
    public String name;
    public boolean enabled = true;
    /** The player who made it, for worlds where players can only change their own. The first one is a UUID. */
    public String owner = "", ownerName = "";
    public Script script;

    public Rule(String id, String name, Script script) {
        this.id = id;
        this.name = name;
        this.script = script;
    }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("id", id);
        o.addProperty("name", name);
        o.addProperty("enabled", enabled);
        o.addProperty("owner", owner);
        o.addProperty("owner_name", ownerName);
        o.add("script", script.toJson(true));
        return o;
    }

    /** @throws RuntimeException if it's broken or too big */
    public static Rule fromJson(JsonObject o) {
        String id = o.get("id").getAsString();
        if (!id.matches("[a-z0-9]{1,32}")) throw new RuleException("the rule has a wrong id");
        String name = o.get("name").getAsString().replaceAll("\\p{Cntrl}", " ");
        Rule rule = new Rule(id, name.substring(0, Math.min(MAX_NAME, name.length())), Script.fromJson(o.getAsJsonObject("script")));
        rule.enabled = !o.has("enabled") || o.get("enabled").getAsBoolean();
        if (o.has("owner")) rule.owner = o.get("owner").getAsString();
        if (o.has("owner_name")) rule.ownerName = o.get("owner_name").getAsString();
        return rule;
    }

    public static Rule parse(String json) {
        if (json.length() > MAX_JSON) throw new RuleException("the rule is too big");
        return fromJson(JsonParser.parseString(json).getAsJsonObject());
    }

    /** The same for two rules that do the same, no matter where their nodes are and what they are called. */
    public String canonical() { return script.toJson(false).toString(); }

    public static String newId() { return java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 12); }
}
