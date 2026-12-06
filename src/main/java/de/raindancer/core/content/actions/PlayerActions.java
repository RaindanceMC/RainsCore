package de.raindancer.core.content.actions;

import net.kyori.adventure.text.minimessage.MiniMessage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.regex.Pattern;

/** Reads actions from YAML and fills their placeholders. No server needed; {@link ActionRunner} carries them out. */
public final class PlayerActions {

    public static final int MAX_SECONDS = 600;
    public static final int MAX_AMPLIFIER = 9;
    public static final double MAX_MULTIPLY = 10.0;

    private static final Pattern NAME = Pattern.compile("[a-z0-9_.\\-/:]+");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([a-z_]+)}");
    private static final List<String> KINDS = List.of("attribute", "potion", "sound", "shuffle-inventory", "message",
            "actionbar", "title", "command");

    private PlayerActions() {
    }

    public record Parsed(List<PlayerAction> actions, List<String> problems) {
    }

    /** {@code raw} as YAML gives a list: one map per action. Broken entries are left out and named in problems. */
    public static Parsed parse(List<?> raw) {
        List<PlayerAction> actions = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        for (int i = 0; i < raw.size(); i++) {
            String where = "Action " + (i + 1) + ": ";
            if (!(raw.get(i) instanceof Map<?, ?> map)) {
                problems.add(where + "not a set of keys");
                continue;
            }
            String kind = KINDS.stream().filter(map::containsKey).findFirst().orElse(null);
            if (kind == null) {
                problems.add(where + "unknown kind (" + map.keySet() + "), known are " + KINDS);
                continue;
            }
            try {
                actions.add(read(kind, map));
            } catch (IllegalArgumentException wrong) {
                problems.add(where + wrong.getMessage());
            }
        }
        return new Parsed(List.copyOf(actions), List.copyOf(problems));
    }

    private static PlayerAction read(String kind, Map<?, ?> map) {
        return switch (kind) {
            case "attribute" -> new PlayerAction.Attribute(name(map, "attribute"),
                    Math.clamp(number(map, "multiply", null), 0.0, MAX_MULTIPLY), seconds(map));
            case "potion" -> new PlayerAction.Potion(name(map, "potion"),
                    (int) Math.clamp(number(map, "amplifier", 0.0), 0, MAX_AMPLIFIER), seconds(map));
            case "sound" -> new PlayerAction.Sound(name(map, "sound"), (float) Math.clamp(number(map, "volume", 1.0), 0.0, 4.0),
                    (float) Math.clamp(number(map, "pitch", 1.0), 0.5, 2.0), Math.clamp(number(map, "behind", 0.0), 0.0, 16.0));
            case "shuffle-inventory" -> new PlayerAction.ShuffleInventory();
            case "message" -> new PlayerAction.Message(text(map, "message"));
            case "actionbar" -> new PlayerAction.ActionBar(text(map, "actionbar"));
            case "title" -> new PlayerAction.Title(text(map, "title"), map.get("subtitle") == null ? "" : String.valueOf(map.get("subtitle")));
            case "command" -> command(map);
            default -> throw new IllegalArgumentException("unknown kind " + kind);
        };
    }

    private static PlayerAction.Command command(Map<?, ?> map) {
        List<String> commands = lines(map.get("command"));
        if (commands.isEmpty()) {
            throw new IllegalArgumentException("command is empty");
        }
        List<String> undo = lines(map.get("undo"));
        if (!undo.isEmpty() && !map.containsKey("seconds")) {
            throw new IllegalArgumentException("undo needs seconds: how long until it runs");
        }
        return new PlayerAction.Command(commands, undo.isEmpty() ? 0 : seconds(map), undo);
    }

    /** One command or a list of them; a leading slash is allowed, as typed in chat. */
    private static List<String> lines(Object raw) {
        List<?> items = raw instanceof List<?> list ? list : raw == null ? List.of() : List.of(raw);
        return items.stream().map(String::valueOf).map(String::strip).filter(line -> !line.isEmpty())
                .map(line -> line.replaceFirst("^/", "")).toList();
    }

    private static String name(Map<?, ?> map, String key) {
        String value = String.valueOf(map.get(key)).strip().toLowerCase(java.util.Locale.ROOT);
        if (!NAME.matcher(value).matches()) {
            throw new IllegalArgumentException(key + " '" + map.get(key) + "' is not a Minecraft name like jump_strength");
        }
        return value;
    }

    private static String text(Map<?, ?> map, String key) {
        String value = map.get(key) == null ? "" : String.valueOf(map.get(key));
        if (value.isBlank()) {
            throw new IllegalArgumentException(key + " is empty");
        }
        return value;
    }

    private static double number(Map<?, ?> map, String key, Double fallback) {
        Object value = map.get(key);
        if (value instanceof Number n) {
            return n.doubleValue();
        }
        if (value == null && fallback != null) {
            return fallback;
        }
        throw new IllegalArgumentException(key + " needs a number");
    }

    private static int seconds(Map<?, ?> map) {
        return (int) Math.clamp(Math.round(number(map, "seconds", null)), 1, MAX_SECONDS);
    }

    /** For chat, action bar and titles: values cannot bring their own MiniMessage tags. */
    public static String fillText(String text, Map<String, String> values) {
        return fill(text, values, MiniMessage.miniMessage()::escapeTags);
    }

    /** For console commands: a viewer's name must not add arguments or a second command. */
    public static String fillCommand(String command, Map<String, String> values) {
        return fill(command, values, value -> value.replaceAll("[^A-Za-z0-9_]", ""));
    }

    private static String fill(String text, Map<String, String> values, java.util.function.UnaryOperator<String> safe) {
        return PLACEHOLDER.matcher(text).replaceAll(m -> {
            String value = values.get(m.group(1));
            return java.util.regex.Matcher.quoteReplacement(value == null ? m.group() : safe.apply(value));
        });
    }

    /** A permutation: nothing lost or doubled. A shuffle that lands on the same order is tried again. */
    public static <T> List<T> shuffled(List<T> slots, Random random) {
        List<T> mixed = new ArrayList<>(slots);
        for (int attempt = 0; attempt < 8 && mixed.size() > 1 && mixed.equals(slots); attempt++) {
            Collections.shuffle(mixed, random);
        }
        return mixed;
    }
}
