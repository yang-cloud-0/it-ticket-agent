package com.example.ticket.assist;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.ticket.ticket.Ticket;
import com.example.ticket.ticket.TicketMapper;
import com.example.ticket.ticket.TicketStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Agent 能调用的工具。全部只读；返回给模型的字段刻意收窄：历史工单只给标题、分类和描述摘要，
 * 不给提交人、处理人等个人信息，避免模型把别人的信息带进回复里。
 */
@Component
@RequiredArgsConstructor
public class AssistTools {
    static final int TOP_K = 3;
    /** 相似工单只在最近解决的这么多张里找，控制每次检索的开销。 */
    static final int HISTORY_WINDOW = 500;
    static final int SNIPPET_CHARS = 160;

    private final KnowledgeBase kb;
    private final TicketMapper ticketMapper;

    public List<AssistResult.Source> searchKb(String query) {
        return kb.search(query, TOP_K).stream()
                .map(c -> new AssistResult.Source(c.id(), c.title() + " / " + c.section(), snippet(c.text())))
                .toList();
    }

    public List<AssistResult.Source> similarTickets(String query, Long excludeId) {
        List<Ticket> history = ticketMapper.selectList(new LambdaQueryWrapper<Ticket>()
                .select(Ticket::getId, Ticket::getTitle, Ticket::getContent, Ticket::getCategory)
                .in(Ticket::getStatus, TicketStatus.RESOLVED, TicketStatus.CLOSED)
                .ne(excludeId != null, Ticket::getId, excludeId)
                .orderByDesc(Ticket::getResolvedAt)
                .last("LIMIT " + HISTORY_WINDOW));
        return new Bm25Index<>(history, t -> t.getTitle() + "\n" + t.getContent()).search(query, TOP_K).stream()
                .map(h -> new AssistResult.Source("T-" + h.doc().getId(),
                        "[" + h.doc().getCategory() + "] " + h.doc().getTitle(), snippet(h.doc().getContent())))
                .toList();
    }

    static String snippet(String s) {
        if (s == null) {
            return "";
        }
        String one = s.replaceAll("\\s+", " ").trim();
        return one.length() <= SNIPPET_CHARS ? one : one.substring(0, SNIPPET_CHARS) + "…";
    }
}
