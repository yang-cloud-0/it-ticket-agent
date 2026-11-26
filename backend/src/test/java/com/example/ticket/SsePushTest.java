package com.example.ticket;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** 起真实端口，用 HTTP 客户端像浏览器一样订阅 SSE，再触发业务事件，验证坐席台和提单人收到推送。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SsePushTest extends IntegrationTestBase {
    @LocalServerPort
    int port;
    final HttpClient http = HttpClient.newHttpClient();
    final ObjectMapper json = new ObjectMapper();

    String login(String user) throws Exception {
        var resp = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/auth/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"username\":\"" + user + "\",\"password\":\"123456\"}")).build(),
                HttpResponse.BodyHandlers.ofString());
        return json.readTree(resp.body()).at("/data/token").asText();
    }

    List<String> subscribe(String token) {
        List<String> lines = new CopyOnWriteArrayList<>();
        CompletableFuture.runAsync(() -> {
            try {
                var resp = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/sse/subscribe?token=" + token)).build(),
                        HttpResponse.BodyHandlers.ofInputStream());
                try (var r = new BufferedReader(new InputStreamReader(resp.body(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        lines.add(line);
                    }
                }
            } catch (Exception ignored) {
            }
        });
        return lines;
    }

    @Test
    void staffAndCreatorReceivePushes() throws Exception {
        String emp = login("emp1"), agent = login("agent_net"), other = login("emp2");
        List<String> agentLines = subscribe(agent), empLines = subscribe(emp), otherLines = subscribe(other);
        await().atMost(Duration.ofSeconds(5)).until(() -> agentLines.contains("event:connected") && empLines.contains("event:connected"));

        var created = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/tickets"))
                .header("Authorization", "Bearer " + emp).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"requestId\":\"" + UUID.randomUUID()
                        + "\",\"title\":\"Wi-Fi 断网\",\"content\":\"会议室无线一直断\"}")).build(), HttpResponse.BodyHandlers.ofString());
        long id = json.readTree(created.body()).at("/data/id").asLong();
        // 异步分类完成 → 坐席台收到 ticket.classified
        await().atMost(Duration.ofSeconds(10)).until(() -> agentLines.contains("event:ticket.classified"));

        http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/tickets/" + id + "/claim"))
                .header("Authorization", "Bearer " + agent).POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
        // 抢单后 → 提单人收到 ticket.updated，无关员工收不到
        await().atMost(Duration.ofSeconds(5)).until(() -> empLines.contains("event:ticket.updated"));
        assertThat(otherLines).doesNotContain("event:ticket.updated", "event:ticket.classified");
    }
}
