package ru.inkvortex.proxybans.config;

import com.velocitypowered.api.command.CommandSource;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;

import java.util.ArrayList;
import java.util.List;

public final class Messages {

    private final PluginConfig config;
    private final MiniMessage miniMessage = MiniMessage.miniMessage();

    public Messages(PluginConfig config) {
        this.config = config;
    }

    public Component format(String key, String... placeholders) {
        String prefix = config.string("messages.prefix", "");
        String template = config.string("messages." + key, key);
        return parse(prefix + template, placeholders);
    }

    public Component kick(String key, String... placeholders) {
        String template = config.string("kick." + key, key);
        return parse(template, placeholders);
    }

    public Component broadcast(String key, String... placeholders) {
        String prefix = config.string("messages.prefix", "");
        String template = config.string("broadcast." + key, key);
        return parse(prefix + template, placeholders);
    }

    public String value(String key) {
        return config.string("messages." + key, key);
    }

    public Component template(String path, String... placeholders) {
        return parse(config.string(path, path), placeholders);
    }

    public String text(String path, String fallback) {
        return config.string(path, fallback);
    }

    public void send(CommandSource source, String key, String... placeholders) {
        source.sendMessage(format(key, placeholders));
    }

    private Component parse(String template, String... placeholders) {
        if (placeholders.length < 2) {
            return miniMessage.deserialize(template);
        }
        List<TagResolver> resolvers = new ArrayList<>();
        for (int i = 0; i + 1 < placeholders.length; i += 2) {
            String name = placeholders[i];
            String value = placeholders[i + 1] == null ? "" : placeholders[i + 1];
            resolvers.add(Placeholder.unparsed(name, value));
        }
        return miniMessage.deserialize(template, TagResolver.resolver(resolvers));
    }
}
