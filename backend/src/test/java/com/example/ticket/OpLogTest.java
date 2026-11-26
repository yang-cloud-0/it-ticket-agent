package com.example.ticket;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

class OpLogTest extends IntegrationTestBase {
    @Autowired
    MockMvc mvc;

    @Test
    void successAndFailureAreBothLogged() throws Exception {
        String emp = TestAuth.login(mvc, "emp1");
        String body = mvc.perform(post("/api/tickets").header("Authorization", emp).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"VPN 连不上\",\"content\":\"在家连公司 VPN 一直超时\"}"))
                .andReturn().getResponse().getContentAsString();
        long id = Long.parseLong(body.replaceAll(".*\"id\":(\\d+).*", "$1"));
        // 员工直接把 NEW 改成 RESOLVED：非法流转，应失败并留下失败日志
        mvc.perform(patch("/api/tickets/" + id + "/status").header("Authorization", emp)
                .contentType(MediaType.APPLICATION_JSON).content("{\"target\":\"RESOLVED\"}"));
        mvc.perform(get("/api/tickets/" + id + "/logs").header("Authorization", emp))
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].action").value("提交工单"))
                .andExpect(jsonPath("$.data[0].success").value(true))
                .andExpect(jsonPath("$.data[1].success").value(false))
                .andExpect(jsonPath("$.data[1].message").value("不能从 NEW 变更为 RESOLVED"))
                .andExpect(jsonPath("$.data[1].username").value("emp1"));
    }
}
