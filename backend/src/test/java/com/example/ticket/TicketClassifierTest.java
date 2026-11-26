package com.example.ticket;

import com.example.ticket.ai.ClassificationResult;
import com.example.ticket.ai.LlmClient;
import com.example.ticket.ai.TicketClassifier;
import com.example.ticket.ticket.Ticket;
import com.example.ticket.ticket.TicketMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/** 用 Mockito 替换大模型，逐一验证每种"模型输出不可用"都会回退规则。 */
class TicketClassifierTest extends IntegrationTestBase {
    @MockitoBean
    LlmClient llm;
    @Autowired
    TicketClassifier classifier;
    @Autowired
    TicketMapper ticketMapper;
    @Autowired
    MockMvc mvc;

    Ticket vpn;

    @BeforeEach
    void setUp() {
        when(llm.available()).thenReturn(true);
        vpn = new Ticket();
        vpn.setId(0L);
        vpn.setTitle("VPN 连不上");
        vpn.setContent("在家连公司 VPN 一直超时，影响开会");
    }

    private ClassificationResult withReply(String reply) {
        when(llm.chat(anyString(), anyString())).thenReturn(reply);
        return classifier.classify(vpn);
    }

    @Test
    void validLlmOutputIsUsed() {
        ClassificationResult r = withReply("```json\n{\"category\":\"NETWORK\",\"priority\":\"P2\",\"assigneeId\":2,"
                + "\"confidence\":0.92,\"reason\":\"VPN 属于网络问题\"}\n```");
        assertThat(r.source()).isEqualTo("LLM");
        assertThat(r.assigneeId()).isEqualTo(2L);
        assertThat(r.priority()).isEqualTo("P2");
    }

    @Test
    void invalidOutputsFallBackToRules() {
        String[] bad = {
                "我觉得是网络问题",                                                                                       // 不是 JSON
                "{\"category\":\"WIFI\",\"priority\":\"P2\",\"assigneeId\":2,\"confidence\":0.9,\"reason\":\"x\"}",  // 枚举不合法
                "{\"category\":\"NETWORK\",\"priority\":\"P2\",\"assigneeId\":2,\"confidence\":0.9}",                // 缺字段
                "{\"category\":\"NETWORK\",\"priority\":\"P2\",\"assigneeId\":999,\"confidence\":0.9,\"reason\":\"x\"}", // 编造坐席
                "{\"category\":\"NETWORK\",\"priority\":\"P2\",\"assigneeId\":2,\"confidence\":0.3,\"reason\":\"x\"}", // 置信度低
        };
        for (String reply : bad) {
            ClassificationResult r = withReply(reply);
            assertThat(r.source()).as(reply).isEqualTo("RULE");
            assertThat(r.category()).isEqualTo("NETWORK");
            assertThat(r.assigneeId()).isEqualTo(2L); // 规则：同技能组负载最低的坐席
        }
    }

    @Test
    void llmExceptionFallsBackAndAsyncFlowWritesResult() throws Exception {
        when(llm.chat(anyString(), anyString())).thenThrow(new RuntimeException("timeout"));
        long id = TestTickets.create(mvc, TestAuth.login(mvc, "emp1"), "打印机卡纸", "三楼打印机一直卡纸");
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            Ticket t = ticketMapper.selectById(id);
            assertThat(t.getAiStatus()).isEqualTo("DONE");
            assertThat(t.getAiSource()).isEqualTo("RULE");
            assertThat(t.getCategory()).isEqualTo("HARDWARE");
            assertThat(t.getAiAssigneeId()).isEqualTo(4L); // agent_hw
        });
    }
}
