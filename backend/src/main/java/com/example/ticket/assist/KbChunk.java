package com.example.ticket.assist;

/** 知识库切块：一篇文章按“## 小节”切开，id 形如 KB-06#2，引用时精确到小节。 */
public record KbChunk(String id, String articleId, String title, String category, String section, String text) {
    /** 参与检索的文本：带上文章标题，否则“排查步骤”这类小节会丢掉主题。 */
    public String indexText() {
        return title + "\n" + section + "\n" + text;
    }
}
