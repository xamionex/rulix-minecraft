package com.rulix.engine;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/** Rules as a text that players can send to each other. */
public final class ShareCode {
    private static final String START = "RULIXMC1-";
    /** So that a small code can't unpack into something huge. */
    private static final int MAX_BYTES = 8_000_000;

    private ShareCode() {}

    public static String write(Collection<Rule> rules) {
        JsonArray all = new JsonArray();
        for (Rule rule : rules) {
            JsonObject o = new JsonObject();
            o.addProperty("name", rule.name);
            o.add("script", rule.script.toJson(true));
            all.add(o);
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (GZIPOutputStream out = new GZIPOutputStream(bytes)) {
            out.write(all.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return START + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes.toByteArray());
    }

    /** @throws RuleException if it isn't one */
    public static List<Rule> read(String code) {
        // chats and forums like to add line breaks
        String text = code.replaceAll("\\s", "");
        if (!text.startsWith(START)) throw new RuleException("There is no code for rules in the clipboard.");
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(Base64.getUrlDecoder().decode(text.substring(START.length()))))) {
            byte[] bytes = in.readNBytes(MAX_BYTES);
            List<Rule> rules = new ArrayList<>();
            for (JsonElement e : JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonArray()) {
                JsonObject o = e.getAsJsonObject();
                o.addProperty("id", Rule.newId());
                rules.add(Rule.fromJson(o));
            }
            return rules;
        } catch (IOException | RuntimeException e) {
            throw new RuleException("This code is broken. Maybe a part of it is missing.");
        }
    }
}
