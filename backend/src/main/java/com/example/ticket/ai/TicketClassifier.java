package com.example.ticket.ai;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.ticket.ticket.Ticket;
import com.example.ticket.ticket.TicketMapper;
import com.example.ticket.user.Role;
import com.example.ticket.user.User;
import com.example.ticket.user.UserMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 分类与处理人推荐：大模型优先，规则兜底。
 *
 * <p>模型输出不可信，必须层层校验后才能用：
 * <ol>
 *   <li>能解析成 JSON（兼容模型在外面包一层 ```json）；</li>
 *   <li>通过 JSON Schema：字段齐全、枚举合法、confidence 在 0~1；</li>
 *   <li>推荐的处理人必须在候选坐席列表里（防止编造 id）；</li>
 *   <li>confidence 不低于阈值。</li>
 * </ol>
 * 任何一步不满足、或模型调用本身失败，都回退到 {@link RuleClassifier} + 同技能组负载最低的坐席。
 */
@Slf4j
@Service
public class TicketClassifier {
    private final LlmClient llm;
    private final RuleClassifier rules;
    private final UserMapper userMapper;
    private final TicketMapper ticketMapper;
    private final ObjectMapper json;
    private final JsonSchema schema;
    private final String promptTemplate;
    private final BigDecimal minConfidence;

    public TicketClassifier(LlmClient llm, RuleClassifier rules, UserMapper userMapper, TicketMapper ticketMapper,
                            ObjectMapper json, @Value("${app.ai.min-confidence}") BigDecimal minConfidence) throws IOException {
        this.llm = llm;
        this.rules = rules;
        this.userMapper = userMapper;
        this.ticketMapper = ticketMapper;
        this.json = json;
        this.minConfidence = minConfidence;
        try (InputStream in = new ClassPathResource("schema/classify.schema.json").getInputStream()) {
            this.schema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(in);
        }
        this.promptTemplate = new ClassPathResource("prompts/classify.txt").getContentAsString(StandardCharsets.UTF_8);
    }

    record Agent(Long id, String name, String group, long openCount) {
    }

    public ClassificationResult classify(Ticket t) {
        List<Agent> agents = candidates();
        if (llm.available()) {
            try {
                String system = promptTemplate.replace("{agents}", agents.stream()
                        .map(a -> "- " + a.id() + "，" + a.name() + "，" + a.group() + "，" + a.openCount())
                        .collect(Collectors.joining("\n")));
                String raw = llm.chat(system, "标题：" + t.getTitle() + "\n描述：" + t.getContent());
                Optional<ClassificationResult> r = validate(raw, agents);
                if (r.isPresent()) {
                    return r.get();
                }
            } catch (Exception e) {
                log.warn("大模型分类失败，回退规则 ticketId={}: {}", t.getId(), e.getMessage());
            }
        }
        return byRules(t, agents);
    }

    /** 返回 empty 表示模型输出不可用，需要回退。 */
    Optional<ClassificationResult> validate(String raw, List<Agent> agents) {
        JsonNode node;
        try {
            node = json.readTree(stripFence(raw));
        } catch (Exception e) {
            log.warn("模型输出不是合法 JSON: {}", abbreviate(raw));
            return Optional.empty();
        }
        Set<ValidationMessage> errors = schema.validate(node);
        if (!errors.isEmpty()) {
            log.warn("模型输出未通过 Schema 校验: {}", errors);
            return Optional.empty();
        }
        Long assignee = node.get("assigneeId").isNull() ? null : node.get("assigneeId").asLong();
        if (assignee != null && agents.stream().noneMatch(a -> a.id().equals(assignee))) {
            log.warn("模型推荐了不存在的坐席 id={}", assignee);
            return Optional.empty();
        }
        BigDecimal confidence = node.get("confidence").decimalValue().setScale(2, RoundingMode.HALF_UP);
        if (confidence.compareTo(minConfidence) < 0) {
            log.info("模型置信度 {} 低于阈值 {}，回退规则", confidence, minConfidence);
            return Optional.empty();
        }
        return Optional.of(new ClassificationResult("LLM", node.get("category").asText(), node.get("priority").asText(),
                assignee, confidence, node.get("reason").asText()));
    }

    ClassificationResult byRules(Ticket t, List<Agent> agents) {
        RuleClassifier.RuleResult r = rules.classify(t.getTitle(), t.getContent());
        Long assignee = agents.stream().filter(a -> a.group().equals(r.category()))
                .min(Comparator.comparingLong(Agent::openCount)).map(Agent::id).orElse(null);
        return new ClassificationResult("RULE", r.category(), r.priority(), assignee, null,
                r.hits() > 0 ? "关键词规则命中 " + r.hits() + " 个" : "未命中关键词，归为其他");
    }

    private List<Agent> candidates() {
        Map<Long, Long> load = new HashMap<>();
        for (Map<String, Object> row : ticketMapper.openCountByAssignee()) {
            load.put(((Number) row.get("assigneeId")).longValue(), ((Number) row.get("cnt")).longValue());
        }
        return userMapper.selectList(new LambdaQueryWrapper<User>().eq(User::getRole, Role.AGENT)).stream()
                .map(u -> new Agent(u.getId(), u.getRealName(), u.getSkillGroup(), load.getOrDefault(u.getId(), 0L)))
                .toList();
    }

    static String stripFence(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.startsWith("```")) {
            s = s.replaceFirst("^```(?:json)?\\s*", "").replaceFirst("```\\s*$", "");
        }
        return s.trim();
    }

    private static String abbreviate(String s) {
        return s == null ? "null" : s.substring(0, Math.min(200, s.length()));
    }
}
