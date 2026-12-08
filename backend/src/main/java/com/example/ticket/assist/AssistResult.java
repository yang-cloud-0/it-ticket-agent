package com.example.ticket.assist;

import java.util.List;

/**
 * 坐席处理建议。
 *
 * @param source           LLM：模型给出的建议；RETRIEVAL_ONLY：模型不可用或输出不合格，只返回检索到的资料
 * @param answer           给坐席的处理建议，RETRIEVAL_ONLY 时为 null
 * @param actions          建议的处理步骤
 * @param citations        建议引用的资料（都经过校验，确实是本次检索返回过的）
 * @param droppedCitations 模型引用了、但本次从没检索到的 id（编造的引用），只记录不展示
 * @param trace            每一步做了什么，方便排查和评测
 * @param fallbackReason   为什么退回 RETRIEVAL_ONLY
 */
public record AssistResult(String source, String answer, List<String> actions, List<Source> citations,
                           List<String> droppedCitations, List<String> trace, String fallbackReason) {

    public record Source(String id, String title, String snippet) {
    }
}
