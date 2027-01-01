package de.raindancer.core.platform.discord;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import de.raindancer.core.platform.discord.DiscordWebhook.Embed;
import de.raindancer.core.platform.discord.DiscordWebhook.Field;
import de.raindancer.core.platform.discord.DiscordWebhook.Reply;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

class DiscordWebhookTest {

    private static final String ADDRESS = "https://discord.com/api/webhooks/1234567890/abc-DEF_123";

    /** Discord, answering whatever the test lined up; 204 once that runs out. */
    private static final class Discord implements DiscordWebhook.Transport {
        final List<String> bodies = new ArrayList<>();
        final Deque<CompletableFuture<Reply>> answers = new ArrayDeque<>();

        @Override
        public CompletableFuture<Reply> post(URI address, String json) {
            bodies.add(json);
            return answers.isEmpty() ? CompletableFuture.completedFuture(new Reply(204, 0)) : answers.poll();
        }

        void will(int status) {
            answers.add(CompletableFuture.completedFuture(new Reply(status, 0)));
        }

        List<String> titles() {
            return bodies.stream().map(body -> embed(body).get("title").getAsString()).toList();
        }
    }

    private final Discord discord = new Discord();
    private final DiscordWebhook webhook = new DiscordWebhook(DiscordWebhook.address(ADDRESS).orElseThrow(), discord, millis -> Runnable::run);

    private static JsonObject embed(String body) {
        return JsonParser.parseString(body).getAsJsonObject().getAsJsonArray("embeds").get(0).getAsJsonObject();
    }

    private static Embed titled(String title) {
        return new Embed(title, "", 0xFF0000, List.of());
    }

    @Test
    @DisplayName("only a real Discord webhook address is taken, so a typo cannot send players' names elsewhere")
    void addresses() {
        assertThat(DiscordWebhook.address(" " + ADDRESS + " ")).contains(URI.create(ADDRESS));
        assertThat(DiscordWebhook.address("https://canary.discord.com/api/webhooks/1/a")).isPresent();
        assertThat(DiscordWebhook.address("https://discordapp.com/api/webhooks/1/a")).isPresent();
        for (String wrong : new String[]{null, "", "off", "http://discord.com/api/webhooks/1/a", "https://discord.com/channels/1/2",
                "https://discord.com.evil.example/api/webhooks/1/a", "https://discord.com@evil.example/api/webhooks/1/a",
                "https://evil.example/discord.com/api/webhooks/1/a", "https://discord.com/api/webhooks/1", "https://discord.com:8443/api/webhooks/1/a",
                "https://discord.com/api/webhooks/1/a b"}) {
            assertThat(DiscordWebhook.address(wrong)).as(String.valueOf(wrong)).isEmpty();
        }
    }

    @Test
    @DisplayName("nothing sent can ping anybody, and a player's text is shown as typed rather than as markdown")
    void harmless() {
        webhook.send(new Embed("**_Steve_**", "@everyone `x`", 0x123456, List.of(new Field("Reason", "[click](https://a.example) ~~no~~"))));

        JsonObject body = JsonParser.parseString(discord.bodies.getFirst()).getAsJsonObject();
        assertThat(body.getAsJsonObject("allowed_mentions").getAsJsonArray("parse")).isEmpty();
        JsonObject embed = embed(discord.bodies.getFirst());
        assertThat(embed.get("title").getAsString()).isEqualTo("\\*\\*\\_Steve\\_\\*\\*");
        assertThat(embed.get("description").getAsString()).isEqualTo("@everyone \\`x\\`");
        assertThat(embed.get("color").getAsInt()).isEqualTo(0x123456);
        assertThat(embed.getAsJsonArray("fields").get(0).getAsJsonObject().get("value").getAsString())
                .isEqualTo("\\[click\\](https\\://a.example) \\~\\~no\\~\\~");
    }

    @Test
    @DisplayName("Discord's limits are kept: too long is cut, and an empty field is left out instead of refusing the message")
    void limits() {
        webhook.send(new Embed("t".repeat(400), "d".repeat(5000), 0, List.of(new Field("a", "v".repeat(2000)), new Field("b", " "))));

        JsonObject embed = embed(discord.bodies.getFirst());
        assertThat(embed.get("title").getAsString()).hasSize(256).endsWith("…");
        assertThat(embed.get("description").getAsString()).hasSize(4096);
        assertThat(embed.getAsJsonArray("fields")).hasSize(1);
        assertThat(embed.getAsJsonArray("fields").get(0).getAsJsonObject().get("value").getAsString()).hasSize(1024);
    }

    @Test
    @DisplayName("one at a time and in order, waiting for the answer")
    void inOrder() {
        CompletableFuture<Reply> slow = new CompletableFuture<>();
        discord.answers.add(slow);
        webhook.send(titled("one"));
        webhook.send(titled("two"));
        assertThat(discord.titles()).containsExactly("one");

        slow.complete(new Reply(204, 0));
        assertThat(discord.titles()).containsExactly("one", "two");
    }

    @Test
    @DisplayName("rate limited, broken or unreachable for a moment: sent again, not lost")
    void retries() {
        discord.will(429);
        discord.will(502);
        discord.answers.add(CompletableFuture.failedFuture(new IOException("no route")));
        webhook.send(titled("one"));
        webhook.send(titled("two"));

        assertThat(discord.titles()).containsExactly("one", "one", "one", "one", "two");
    }

    @Test
    @DisplayName("Discord down for good costs that message, and the next one is still tried")
    void givesUpOnOne() {
        for (int i = 0; i < DiscordWebhook.TRIES; i++) {
            discord.will(500);
        }
        webhook.send(titled("one"));
        webhook.send(titled("two"));

        assertThat(discord.titles()).hasSize(DiscordWebhook.TRIES + 1).endsWith("two");
    }

    @Test
    @DisplayName("a deleted webhook is not asked again, and says so")
    void gone() {
        discord.will(404);
        webhook.send(titled("one"));
        webhook.send(titled("two"));

        assertThat(discord.bodies).hasSize(1);
        assertThat(webhook.isGone()).isTrue();
    }

    @Test
    @DisplayName("a pile-up drops the newest instead of growing without end")
    void bounded() {
        discord.answers.add(new CompletableFuture<>());
        int taken = 0;
        for (int i = 0; i < 500; i++) {
            taken += webhook.send(titled("n" + i)) ? 1 : 0;
        }
        assertThat(taken).isEqualTo(DiscordWebhook.WAITING + 1);
    }

    @Test
    @DisplayName("closed means closed")
    void closed() {
        webhook.close();
        assertThat(webhook.send(titled("one"))).isFalse();
        assertThat(discord.bodies).isEmpty();
    }
}
