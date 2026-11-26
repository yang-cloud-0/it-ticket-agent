package com.example.ticket;

import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** 测试辅助：以某个员工身份提一张工单，返回工单 id。 */
public final class TestTickets {
    private TestTickets() {
    }

    public static long create(MockMvc mvc, String token, String title, String content) throws Exception {
        String body = mvc.perform(post("/api/tickets").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"" + UUID.randomUUID() + "\",\"title\":\"" + title
                                + "\",\"content\":\"" + content + "\"}"))
                .andReturn().getResponse().getContentAsString();
        return Long.parseLong(body.replaceAll(".*?\"id\":(\\d+).*", "$1"));
    }
}
