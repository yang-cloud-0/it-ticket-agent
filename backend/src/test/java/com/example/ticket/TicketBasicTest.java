package com.example.ticket;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TicketBasicTest extends IntegrationTestBase {
    @Autowired
    MockMvc mvc;

    @Test
    void blankTitleIs400WithChineseMessage() throws Exception {
        mvc.perform(post("/api/tickets").header("Authorization", TestAuth.login(mvc, "emp1"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"\",\"content\":\"VPN 连不上\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("title：标题不能为空"));
    }

    @Test
    void employeeOnlySeesOwnTicketsAndPagingWorks() throws Exception {
        String emp1 = TestAuth.login(mvc, "emp1");
        String emp2 = TestAuth.login(mvc, "emp2");
        long mine = 0;
        for (int i = 0; i < 3; i++) {
            String body = mvc.perform(post("/api/tickets").header("Authorization", emp1)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"title\":\"打印机卡纸 " + i + "\",\"content\":\"三楼打印机\"}"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            mine = Long.parseLong(body.replaceAll(".*\"id\":(\\d+).*", "$1"));
        }
        mvc.perform(get("/api/tickets?page=1&size=2").header("Authorization", emp1))
                .andExpect(jsonPath("$.data.records.length()").value(2))   // 分页拦截器生效：只返回 2 条
                .andExpect(jsonPath("$.data.total", greaterThanOrEqualTo(3)));
        // emp2 的列表里只会出现 emp2 自己的工单（emp2 是第 7 个演示账号）
        mvc.perform(get("/api/tickets?size=100").header("Authorization", emp2))
                .andExpect(jsonPath("$.data.records[*].creatorId", everyItem(is(7))));
        // emp2 访问 emp1 的工单 → 404；坐席可以看
        mvc.perform(get("/api/tickets/" + mine).header("Authorization", emp2)).andExpect(status().isNotFound());
        mvc.perform(get("/api/tickets/" + mine).header("Authorization", TestAuth.login(mvc, "agent_hw")))
                .andExpect(status().isOk());
        // 坐席不能提单
        mvc.perform(post("/api/tickets").header("Authorization", TestAuth.login(mvc, "agent_hw"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"x\",\"content\":\"y\"}"))
                .andExpect(status().isForbidden());
    }
}
