package com.example.ticket;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** 测试辅助：用演示账号登录拿 token。 */
public final class TestAuth {
    private static final ObjectMapper JSON = new ObjectMapper();

    private TestAuth() {
    }

    public static String login(MockMvc mvc, String username) throws Exception {
        String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"123456\"}"))
                .andReturn().getResponse().getContentAsString();
        JsonNode node = JSON.readTree(body);
        return "Bearer " + node.at("/data/token").asText();
    }
}
