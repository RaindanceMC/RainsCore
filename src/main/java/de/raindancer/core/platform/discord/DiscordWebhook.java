package de.raindancer.core.platform.discord;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import de.raindancer.core.platform.log.Log;
import de.raindancer.core.platform.log.LogChannel;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.LongFunction;
import java.util.regex.Pattern;

/**
 * Posts into one Discord channel through its webhook: in order, never on a server thread, and never pinging anybody.
 *
 * <p>The address is a credential, since whoever has it can post there: keep it in {@code RainsCore.secrets()},
 * never in a settings file. This class does not log it either.
 */
public final class DiscordWebhook implements AutoCloseable {

    static final int TRIES = 5;
    static final int WAITING = 100;

    private static final LogChannel log = Log.of("discord");
    private static final Pattern ADDRESS = Pattern.compile(
            "https://(?:(?:ptb|canary)\\.)?discord(?:app)?\\.com/api/(?:v\\d+/)?webhooks/\\d+/[\\w-]+");
    private static final Pattern MARKDOWN = Pattern.compile("([\\\\*_~`|>\\[\\]#:-])");
    private static final int LONGEST_TITLE = 256;
    private static final int LONGEST_TEXT = 4096;
    private static final int LONGEST_FIELD = 1024;
    private static final int MOST_FIELDS = 25;

    public record Field(String name, String value) {
    }

    /** One message. Everything in it is shown as written; markdown in it does nothing. */
    public record Embed(String title, String text, int colour, List<Field> fields) {
    }

    interface Transport {
        CompletableFuture<Reply> post(URI address, String json);

        default void close() {
        }
    }

    record Reply(int status, double retryAfterSeconds) {
    }

    private final URI address;
    private final Transport transport;
    private final LongFunction<Executor> after;
    private final Deque<String> waiting = new ArrayDeque<>();
    private boolean sending;
    private boolean closed;
    private boolean gone;

    public DiscordWebhook(URI address) {
        this(address, new Https(), millis -> CompletableFuture.delayedExecutor(millis, TimeUnit.MILLISECONDS));
    }

    DiscordWebhook(URI address, Transport transport, LongFunction<Executor> after) {
        this.address = address;
        this.transport = transport;
        this.after = after;
    }

    /** The webhook somebody pasted, if it is one of Discord's. */
    public static Optional<URI> address(String typed) {
        String cleaned = typed == null ? "" : typed.strip();
        return ADDRESS.matcher(cleaned).matches() ? Optional.of(URI.create(cleaned)) : Optional.empty();
    }

    /** @return whether it was taken; not when closed, when the webhook was deleted, or when too many are waiting */
    public boolean send(Embed embed) {
        String json = json(embed);
        synchronized (this) {
            if (closed || gone || waiting.size() >= WAITING) {
                return false;
            }
            if (sending) {
                waiting.add(json);
                return true;
            }
            sending = true;
        }
        post(json, 1);
        return true;
    }

    /** Whether Discord said this webhook does not exist (any more). */
    public synchronized boolean isGone() {
        return gone;
    }

    @Override
    public void close() {
        synchronized (this) {
            closed = true;
            waiting.clear();
        }
        transport.close();
    }

    private void post(String json, int attempt) {
        transport.post(address, json).whenComplete((reply, failure) -> {
            int status = failure == null ? reply.status() : 0;
            if (status >= 200 && status < 300) {
                next();
            } else if (status == 401 || status == 403 || status == 404) {
                synchronized (this) {
                    gone = true;
                    sending = false;
                    waiting.clear();
                }
                log.warn("Discord answered {}: the webhook was deleted or is wrong, so nothing more is posted there.", status);
            } else if (attempt < TRIES && (status == 0 || status == 429 || status >= 500)) {
                long wait = Math.max((long) (failure == null ? reply.retryAfterSeconds() * 1000 : 0), 1000L << attempt);
                after.apply(wait).execute(() -> post(json, attempt + 1));
            } else {
                log.warn("A message to Discord was not taken ({}).", failure == null ? "answer " + status : failure.getMessage());
                next();
            }
        });
    }

    private void next() {
        String json;
        synchronized (this) {
            json = closed ? null : waiting.poll();
            sending = json != null;
        }
        if (json != null) {
            post(json, 1);
        }
    }

    private static String json(Embed embed) {
        JsonObject shown = new JsonObject();
        shown.addProperty("title", plain(embed.title(), LONGEST_TITLE));
        shown.addProperty("description", plain(embed.text(), LONGEST_TEXT));
        shown.addProperty("color", embed.colour());
        JsonArray fields = new JsonArray();
        for (Field field : embed.fields()) {
            if (field.value() == null || field.value().isBlank() || fields.size() == MOST_FIELDS) {
                continue;
            }
            JsonObject one = new JsonObject();
            one.addProperty("name", plain(field.name(), LONGEST_TITLE));
            one.addProperty("value", plain(field.value(), LONGEST_FIELD));
            one.addProperty("inline", true);
            fields.add(one);
        }
        shown.add("fields", fields);
        JsonArray embeds = new JsonArray();
        embeds.add(shown);
        JsonObject nobody = new JsonObject();
        nobody.add("parse", new JsonArray());
        JsonObject body = new JsonObject();
        body.add("embeds", embeds);
        body.add("allowed_mentions", nobody);
        return body.toString();
    }

    private static String plain(String text, int longest) {
        String escaped = MARKDOWN.matcher(text == null ? "" : text).replaceAll("\\\\$1");
        return escaped.length() <= longest ? escaped : escaped.substring(0, longest - 1) + "…";
    }

    private static final class Https implements Transport {

        private HttpClient client;

        private synchronized HttpClient client() {
            if (client == null) {
                client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
            }
            return client;
        }

        @Override
        public CompletableFuture<Reply> post(URI address, String json) {
            HttpRequest request = HttpRequest.newBuilder(address).timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json)).build();
            return client().sendAsync(request, HttpResponse.BodyHandlers.ofString())
                    .thenApply(answer -> new Reply(answer.statusCode(), retryAfter(answer.body())));
        }

        private static double retryAfter(String body) {
            try {
                return JsonParser.parseString(body).getAsJsonObject().get("retry_after").getAsDouble();
            } catch (RuntimeException notSaid) {
                return 0;
            }
        }

        @Override
        public synchronized void close() {
            if (client != null) {
                client.shutdownNow();
            }
        }
    }
}
