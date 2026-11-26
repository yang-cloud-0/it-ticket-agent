package com.example.ticket;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthTest extends IntegrationTestBase {
    @Autowired
    MockMvc mvc;

    @Test
    void wrongPasswordIs401WithChineseMessage() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"emp1\",\"password\":\"bad\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("用户名或密码错误"));
    }

    @Test
    void blankUsernameIs400() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"\",\"password\":\"x\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000));
    }

    @Test
    void tokenRequiredAndRoleChecked() throws Exception {
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
        String emp = TestAuth.login(mvc, "emp1");
        mvc.perform(get("/api/auth/me").header("Authorization", emp))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("EMPLOYEE"));
        // 员工访问管理员接口 → 403；管理员 → 200
        mvc.perform(get("/api/users").header("Authorization", emp)).andExpect(status().isForbidden());
        mvc.perform(get("/api/users").header("Authorization", TestAuth.login(mvc, "admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(7));
    }

    @Test
    void agentListHidesPasswordAndIsStaffOnly() throws Exception {
        mvc.perform(get("/api/users/agents").header("Authorization", TestAuth.login(mvc, "emp1")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/users/agents").header("Authorization", TestAuth.login(mvc, "agent_net")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(4))
                .andExpect(jsonPath("$.data[0].passwordHash").doesNotExist());
    }
}
