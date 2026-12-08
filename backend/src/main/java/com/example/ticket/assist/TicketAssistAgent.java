package com.example.ticket.assist;

import com.example.ticket.ai.LlmClient;
import com.example.ticket.ticket.Ticket;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 坐席处理助手：一个手写的工具调用循环（ReAct 风格）。
 *
 * <p>每一步把“工单 + 之前所有工具调用和结果”交给模型，模型要么调一个工具，要么给出结论。
 * 循环由代码控制而不是交给框架，是为了把几条护栏放在看得见、测得到的地方：
 * <ul>
 *   <li>工具白名单，未知工具不执行；</li>
 *   <li>最多 {@link #MAX_STEPS} 次工具调用，同一工具同一查询重复调用直接拒绝，防止死循环烧 token；</li>
 *   <li>结论里的引用必须是本次真的检索到过的 id，编造的引用剔除；一条有效引用都没有的结论不采用；</li>
 *   <li>模型不可用、输出连续不合格或步数耗尽，都退回“只给检索资料”，坐席照样能用。</li>
 * </ul>
 */
@Slf4j
@Service
public class TicketAssistAgent {
    static final int MAX_STEPS = 4;
    /** 允许模型连续输出不合格的次数，超过就放弃。 */
    static final int MAX_FORMAT_ERRORS = 2;

    private final LlmClient llm;
    private final AssistTools tools;
    private final ObjectMapper json;
    private final String systemPrompt;

    public TicketAssistAgent(LlmClient llm, AssistTools tools, ObjectMapper json) throws IOException {
        this.llm = llm;
        this.tools = tools;
        this.json = json;
        this.systemPrompt = new ClassPathResource("prompts/assist.txt").getContentAsString(StandardCharsets.UTF_8)
                .replace("{maxSteps}", String.valueOf(MAX_STEPS));
    }

    public AssistResult assist(Ticket ticket) {
        String ticketText = "标题：" + ticket.getTitle() + "\n描述：" + ticket.getContent();
        List<String> trace = new ArrayList<>();
        if (!llm.available()) {
            return retrievalOnly(ticket, trace, "未配置大模型");
        }
        StringBuilder scratchpad = new StringBuilder();
        Map<String, AssistResult.Source> seen = new LinkedHashMap<>();
        Set<String> calls = new HashSet<>();
        int toolCalls = 0;
        int formatErrors = 0;
        while (true) {
            String raw;
            try {
                raw = llm.chat(systemPrompt, "工单：\n" + ticketText + "\n\n已完成的步骤：\n"
                        + (scratchpad.isEmpty() ? "（无）" : scratchpad));
            } catch (Exception e) {
                log.warn("处理助手调用模型失败 ticketId={}: {}", ticket.getId(), e.getMessage());
                return retrievalOnly(ticket, trace, "模型调用失败");
            }
            JsonNode node = parse(raw);
            String action = node == null ? null : node.path("action").asText(null);
            if (action == null) {
                trace.add("模型输出不是合法的 JSON 动作");
                if (++formatErrors > MAX_FORMAT_ERRORS) {
                    return retrievalOnly(ticket, trace, "模型连续输出不合格");
                }
                scratchpad.append("- 上一次输出格式错误，请只输出一个 JSON 对象\n");
                continue;
            }
            formatErrors = 0;
            if ("final".equals(action)) {
                return finish(ticket, node, seen, trace);
            }
            if (!"search_kb".equals(action) && !"similar_tickets".equals(action)) {
                trace.add("拒绝未知工具：" + action);
                scratchpad.append("- 工具 ").append(action).append(" 不存在，只能用 search_kb / similar_tickets\n");
                continue;
            }
            String query = node.path("query").asText("").trim();
            if (toolCalls >= MAX_STEPS) {
                trace.add("工具调用超过 " + MAX_STEPS + " 次，停止");
                return retrievalOnly(ticket, trace, "步数耗尽");
            }
            if (query.isEmpty() || !calls.add(action + "|" + query)) {
                trace.add("拒绝空查询或重复调用：" + action + "(" + query + ")");
                scratchpad.append("- ").append(action).append("(").append(query)
                        .append(") 是空查询或已经调用过，请换个检索词，或者给出结论\n");
                toolCalls++;
                continue;
            }
            toolCalls++;
            List<AssistResult.Source> found = "search_kb".equals(action)
                    ? tools.searchKb(query) : tools.similarTickets(query, ticket.getId());
            found.forEach(s -> seen.putIfAbsent(s.id(), s));
            trace.add(action + "(" + query + ") -> " + found.stream().map(AssistResult.Source::id).toList());
            scratchpad.append("- ").append(action).append("(").append(query).append(") 返回：\n");
            if (found.isEmpty()) {
                scratchpad.append("  （没有结果）\n");
            }
            found.forEach(s -> scratchpad.append("  [").append(s.id()).append("] ").append(s.title())
                    .append("：").append(s.snippet()).append('\n'));
        }
    }

    private AssistResult finish(Ticket ticket, JsonNode node, Map<String, AssistResult.Source> seen,
                                List<String> trace) {
        String answer = node.path("answer").asText("").trim();
        List<String> actions = new ArrayList<>();
        node.path("actions").forEach(a -> actions.add(a.asText()));
        List<AssistResult.Source> cited = new ArrayList<>();
        List<String> dropped = new ArrayList<>();
        for (JsonNode c : node.path("citations")) {
            AssistResult.Source s = seen.get(c.asText());
            if (s != null) {
                if (!cited.contains(s)) {
                    cited.add(s);
                }
            } else {
                dropped.add(c.asText());
            }
        }
        if (!dropped.isEmpty()) {
            trace.add("剔除未检索到的引用：" + dropped);
        }
        if (answer.isEmpty()) {
            return retrievalOnly(ticket, trace, "结论为空");
        }
        if (cited.isEmpty()) {
            // 没有任何依据的建议不给坐席看：宁可只给资料，也不给一段可能是编的话
            return retrievalOnly(ticket, trace, "结论没有有效引用");
        }
        trace.add("给出结论，引用 " + cited.stream().map(AssistResult.Source::id).toList());
        return new AssistResult("LLM", answer, actions, cited, dropped, trace, null);
    }

    AssistResult retrievalOnly(Ticket ticket, List<String> trace, String reason) {
        String query = ticket.getTitle() + " " + ticket.getContent();
        List<AssistResult.Source> sources = new ArrayList<>(tools.searchKb(query));
        sources.addAll(tools.similarTickets(query, ticket.getId()));
        trace.add("退回只给检索资料：" + reason);
        return new AssistResult("RETRIEVAL_ONLY", null, List.of(), sources, List.of(), trace, reason);
    }

    private JsonNode parse(String raw) {
        try {
            String s = raw == null ? "" : raw.trim();
            if (s.startsWith("```")) {
                s = s.replaceFirst("^```(?:json)?\\s*", "").replaceFirst("```\\s*$", "").trim();
            }
            JsonNode n = json.readTree(s);
            return n != null && n.isObject() ? n : null;
        } catch (Exception e) {
            return null;
        }
    }
}
