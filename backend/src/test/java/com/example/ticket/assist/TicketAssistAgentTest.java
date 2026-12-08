package com.example.ticket.assist;

import com.example.ticket.ai.LlmClient;
import com.example.ticket.ticket.Ticket;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 用“按顺序回放回复”的假模型逐条验证循环的护栏，不需要 Key，也不起 Spring。 */
class TicketAssistAgentTest {
    static final AssistResult.Source KB_VPN = new AssistResult.Source("KB-01#2", "VPN / 排查步骤", "切换接入点");
    static final AssistResult.Source T_OLD = new AssistResult.Source("T-7", "[NETWORK] VPN 超时", "换华东2后恢复");

    ScriptedLlm llm;
    AssistTools tools;
    TicketAssistAgent agent;
    Ticket ticket;

    static class ScriptedLlm implements LlmClient {
        final Deque<String> replies = new ArrayDeque<>();
        final List<String> prompts = new ArrayList<>();
        boolean available = true;

        ScriptedLlm then(String reply) {
            replies.add(reply);
            return this;
        }

        @Override
        public String chat(String system, String user) {
            prompts.add(user);
            if (replies.isEmpty()) {
                throw new AssertionError("模型被多调用了一次");
            }
            String r = replies.poll();
            if ("THROW".equals(r)) {
                throw new RuntimeException("timeout");
            }
            return r;
        }

        @Override
        public boolean available() {
            return available;
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        llm = new ScriptedLlm();
        tools = mock(AssistTools.class);
        when(tools.searchKb(anyString())).thenReturn(List.of(KB_VPN));
        when(tools.similarTickets(anyString(), any())).thenReturn(List.of(T_OLD));
        agent = new TicketAssistAgent(llm, tools, new ObjectMapper());
        ticket = new Ticket();
        ticket.setId(42L);
        ticket.setTitle("VPN 连不上");
        ticket.setContent("在家连公司 VPN 一直超时");
    }

    @Test
    void searchesThenAnswersWithVerifiedCitations() {
        llm.then("{\"action\":\"search_kb\",\"query\":\"VPN 超时\"}")
                .then("```json\n{\"action\":\"similar_tickets\",\"query\":\"VPN 超时\"}\n```")
                .then("{\"action\":\"final\",\"answer\":\"先切换接入点\",\"actions\":[\"切到华东2\"],"
                        + "\"citations\":[\"KB-01#2\",\"T-7\"]}");
        AssistResult r = agent.assist(ticket);
        assertThat(r.source()).isEqualTo("LLM");
        assertThat(r.citations()).containsExactly(KB_VPN, T_OLD);
        assertThat(r.actions()).containsExactly("切到华东2");
        verify(tools).similarTickets("VPN 超时", 42L); // 检索历史工单时排除当前这张
        // 第二次调用模型时，上一步的工具结果已经在上下文里
        assertThat(llm.prompts.get(1)).contains("[KB-01#2]");
    }

    @Test
    void fabricatedCitationsAreDroppedButAnswerKeptWhenOneIsReal() {
        llm.then("{\"action\":\"search_kb\",\"query\":\"VPN\"}")
                .then("{\"action\":\"final\",\"answer\":\"切换接入点\",\"citations\":[\"KB-01#2\",\"KB-99#1\"]}");
        AssistResult r = agent.assist(ticket);
        assertThat(r.source()).isEqualTo("LLM");
        assertThat(r.citations()).containsExactly(KB_VPN);
        assertThat(r.droppedCitations()).containsExactly("KB-99#1");
    }

    @Test
    void answerWithoutAnyRealCitationIsNotShown() {
        // 没查资料直接下结论，引用全是编的
        llm.then("{\"action\":\"final\",\"answer\":\"重装系统即可\",\"citations\":[\"KB-03#1\"]}");
        AssistResult r = agent.assist(ticket);
        assertThat(r.source()).isEqualTo("RETRIEVAL_ONLY");
        assertThat(r.answer()).isNull();
        assertThat(r.fallbackReason()).isEqualTo("结论没有有效引用");
        assertThat(r.citations()).containsExactly(KB_VPN, T_OLD); // 坐席仍能看到检索到的资料
    }

    @Test
    void unknownToolIsRejectedAndNotExecuted() {
        llm.then("{\"action\":\"reset_password\",\"query\":\"emp1\"}")
                .then("{\"action\":\"search_kb\",\"query\":\"VPN\"}")
                .then("{\"action\":\"final\",\"answer\":\"a\",\"citations\":[\"KB-01#2\"]}");
        AssistResult r = agent.assist(ticket);
        assertThat(r.source()).isEqualTo("LLM");
        assertThat(r.trace()).anyMatch(s -> s.contains("拒绝未知工具：reset_password"));
        assertThat(llm.prompts.get(1)).contains("不存在");
    }

    @Test
    void repeatedCallIsRejectedAndLoopStopsAfterMaxSteps() {
        for (int i = 0; i < 10; i++) {
            llm.then("{\"action\":\"search_kb\",\"query\":\"VPN\"}");
        }
        AssistResult r = agent.assist(ticket);
        assertThat(r.source()).isEqualTo("RETRIEVAL_ONLY");
        assertThat(r.fallbackReason()).isEqualTo("步数耗尽");
        // 第 1 次真正执行；第 2~4 次是重复调用被拒；第 5 次超过上限停止。加上兜底检索共 2 次 searchKb
        verify(tools, times(2)).searchKb(anyString());
        assertThat(llm.prompts).hasSize(TicketAssistAgent.MAX_STEPS + 1);
    }

    @Test
    void malformedOutputIsRetriedThenGivenUp() {
        llm.then("好的，我来帮你看看").then("{\"oops\":1}").then("[]");
        AssistResult r = agent.assist(ticket);
        assertThat(r.source()).isEqualTo("RETRIEVAL_ONLY");
        assertThat(r.fallbackReason()).isEqualTo("模型连续输出不合格");
        assertThat(llm.prompts).hasSize(TicketAssistAgent.MAX_FORMAT_ERRORS + 1);
    }

    @Test
    void modelFailureOrMissingKeyFallsBackToRetrieval() {
        llm.then("THROW");
        assertThat(agent.assist(ticket).fallbackReason()).isEqualTo("模型调用失败");

        llm.available = false;
        AssistResult r = agent.assist(ticket);
        assertThat(r.fallbackReason()).isEqualTo("未配置大模型");
        assertThat(r.citations()).isNotEmpty();
    }

    @Test
    void emptyResultsAreReportedToModel() {
        when(tools.similarTickets(anyString(), any())).thenReturn(List.of());
        llm.then("{\"action\":\"similar_tickets\",\"query\":\"打印机\"}")
                .then("{\"action\":\"final\",\"answer\":\"资料不足，请补充报错截图\",\"citations\":[]}");
        AssistResult r = agent.assist(ticket);
        assertThat(llm.prompts.get(1)).contains("没有结果");
        assertThat(r.source()).isEqualTo("RETRIEVAL_ONLY");
        verify(tools, never()).searchKb("打印机");
    }
}
