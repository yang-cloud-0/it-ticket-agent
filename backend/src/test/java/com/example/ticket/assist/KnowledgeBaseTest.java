package com.example.ticket.assist;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 纯单元测试，不起 Spring、不连库。 */
class KnowledgeBaseTest {
    static final EmbeddingClient OFF = new EmbeddingClient() {
        public boolean available() {
            return false;
        }

        public List<float[]> embed(List<String> texts) {
            throw new UnsupportedOperationException();
        }
    };

    @Test
    void articlesAreChunkedBySectionWithTitleKept() throws Exception {
        List<KbChunk> chunks = KnowledgeBase.loadClasspath();
        assertThat(chunks.stream().map(KbChunk::articleId).distinct()).hasSize(12);
        assertThat(chunks).extracting(KbChunk::id).doesNotHaveDuplicates();
        assertThat(chunks).allSatisfy(c -> assertThat(c.text()).isNotBlank());
    }

    @Test
    void parseSplitsSections() {
        List<KbChunk> c = KnowledgeBase.parse("KB-99", "# 标题\ncategory: NETWORK\n\n## 现象\nA\n\n## 排查步骤\n1. B\n");
        assertThat(c).extracting(KbChunk::id).containsExactly("KB-99#1", "KB-99#2");
        assertThat(c.get(1).indexText()).contains("标题").contains("排查步骤").contains("1. B");
        assertThat(c.get(0).category()).isEqualTo("NETWORK");
    }

    @Test
    void tokenizerMixesHanUnigramsBigramsAndLatinWords() {
        assertThat(Bm25Index.tokenize("VPN连不上"))
                .containsExactly("vpn", "连", "不", "连不", "上", "不上");
    }

    /**
     * 检索评测：24 条用员工口吻改写的问题（尽量不照抄文档原词），看正确的文章是否排进前 3。
     * 阈值按实测结果设，防止以后改切词、改切块时检索质量悄悄变差。
     */
    @Test
    void bm25RetrievalEval() throws Exception {
        assertThat(recallAt3("eval/kb-retrieval.jsonl")).isGreaterThanOrEqualTo(RECALL_EASY);
    }

    /**
     * 困难集：16 条刻意避开文档原词的说法（“屏幕变蓝”而不是“蓝屏”，“在外地访问不了系统”而不是“VPN”）。
     * 纯关键词检索在这里会掉分，这正是要接向量检索的原因；配 Key 后可以用同一份数据对比混合检索。
     */
    @Test
    void bm25RetrievalEvalHard() throws Exception {
        assertThat(recallAt3("eval/kb-retrieval-hard.jsonl")).isGreaterThanOrEqualTo(RECALL_HARD);
    }

    static final double RECALL_EASY = 1.0;
    static final double RECALL_HARD = 0.8;  // 实测 13/16 = 0.8125

    private double recallAt3(String file) throws Exception {
        KnowledgeBase kb = new KnowledgeBase(KnowledgeBase.loadClasspath(), OFF);
        ObjectMapper json = new ObjectMapper();
        String lines = new ClassPathResource(file).getContentAsString(StandardCharsets.UTF_8);
        int total = 0, hit1 = 0, hit3 = 0;
        double mrr = 0;
        List<String> misses = new ArrayList<>();
        for (String line : lines.split("\n")) {
            if (line.isBlank()) {
                continue;
            }
            JsonNode n = json.readTree(line);
            List<String> got = kb.search(n.get("q").asText(), 3).stream().map(KbChunk::articleId).toList();
            String expect = n.get("expect").asText();
            total++;
            int rank = got.indexOf(expect);
            if (rank == 0) {
                hit1++;
            }
            if (rank >= 0) {
                hit3++;
                mrr += 1.0 / (rank + 1);
            } else {
                misses.add(n.get("q").asText() + " -> " + got);
            }
        }
        System.out.printf("KB-EVAL %s total=%d hit@1=%d hit@3=%d recall@3=%.3f mrr=%.3f misses=%s%n",
                file, total, hit1, hit3, (double) hit3 / total, mrr / total, misses);
        return (double) hit3 / total;
    }

    @Test
    void rrfRewardsDocumentsRankedHighByBothRetrievers() {
        KbChunk a = chunk("A"), b = chunk("B"), c = chunk("C");
        // a 在两路都排第二，b 只在第一路排第一，c 只在第二路排第一
        List<KbChunk> fused = KnowledgeBase.rrf(List.of(List.of(b, a), List.of(c, a)), 3);
        assertThat(fused.get(0)).isEqualTo(a);
    }

    @Test
    void semanticRetrieverIsFusedWhenAvailableAndFailureFallsBackToBm25() {
        List<KbChunk> chunks = List.of(chunk("VPN 连接超时"), chunk("打印机卡纸"));
        EmbeddingClient fake = new EmbeddingClient() {
            public boolean available() {
                return true;
            }

            // 假向量：含“打印”的文本指向 x 轴，其余指向 y 轴
            public List<float[]> embed(List<String> texts) {
                return texts.stream().map(t -> t.contains("打印") || t.contains("出纸")
                        ? new float[]{1, 0} : new float[]{0, 1}).toList();
            }
        };
        // “出纸”这个词 BM25 完全匹配不到，只有向量那一路能找到打印机
        assertThat(new KnowledgeBase(chunks, fake).search("出纸", 1)).extracting(KbChunk::text)
                .containsExactly("打印机卡纸");
        EmbeddingClient broken = new EmbeddingClient() {
            public boolean available() {
                return true;
            }

            public List<float[]> embed(List<String> texts) {
                throw new IllegalStateException("401");
            }
        };
        assertThat(new KnowledgeBase(chunks, broken).search("VPN 超时", 1)).extracting(KbChunk::text)
                .containsExactly("VPN 连接超时");
    }

    private static KbChunk chunk(String text) {
        return new KbChunk(text, text, text, "X", "s", text);
    }
}
