package com.example.ticket.assist;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * IT 知识库检索：BM25 关键词检索 + 向量检索，用 RRF 融合。
 *
 * <p>向量检索只在配置了 Key 时启用；文章向量在第一次检索时批量计算并缓存（知识库只有几十个小节，
 * 不值得为它引入向量数据库）。向量化失败不影响主流程，直接退化为纯 BM25。
 */
@Slf4j
@Component
public class KnowledgeBase {
    /** RRF 常数，取论文和多数实现的默认值 60：排名靠后的结果贡献衰减得慢一些，避免单路结果独大。 */
    static final int RRF_K = 60;
    /** 每一路先取多少个候选再融合。 */
    static final int CANDIDATES = 8;

    private final List<KbChunk> chunks;
    private final Bm25Index<KbChunk> bm25;
    private final EmbeddingClient embeddings;
    private volatile float[][] vectors;

    @Autowired
    public KnowledgeBase(EmbeddingClient embeddings) throws IOException {
        this(loadClasspath(), embeddings);
    }

    KnowledgeBase(List<KbChunk> chunks, EmbeddingClient embeddings) {
        this.chunks = List.copyOf(chunks);
        this.bm25 = new Bm25Index<>(this.chunks, KbChunk::indexText);
        this.embeddings = embeddings;
        log.info("知识库加载完成：{} 个小节", chunks.size());
    }

    public List<KbChunk> all() {
        return chunks;
    }

    public List<KbChunk> search(String query, int topK) {
        List<KbChunk> keyword = bm25.search(query, CANDIDATES).stream().map(Bm25Index.Hit::doc).toList();
        List<KbChunk> semantic = semanticSearch(query);
        List<KbChunk> ranked = semantic.isEmpty() ? keyword : rrf(List.of(keyword, semantic), CANDIDATES);
        return onePerArticle(ranked, topK);
    }

    /**
     * 每篇文章只留排名最高的一个小节。不去重时，同一篇文章的“现象”“排查步骤”“处理说明”经常一起占满前 3，
     * 模型拿到的三条资料其实是同一篇。去重后给模型的资料更多样；困难集 recall@3 去重前后都是 13/16，
     * 没有因此提升，作用是信息多样性而不是召回率。
     */
    static List<KbChunk> onePerArticle(List<KbChunk> ranked, int topK) {
        Set<String> articles = new HashSet<>();
        List<KbChunk> out = new ArrayList<>();
        for (KbChunk c : ranked) {
            if (out.size() == topK) {
                break;
            }
            if (articles.add(c.articleId())) {
                out.add(c);
            }
        }
        return out;
    }

    /** Reciprocal Rank Fusion：只看名次不看分数，BM25 分数和余弦相似度量纲不同也能直接融合。 */
    static List<KbChunk> rrf(List<List<KbChunk>> rankings, int topK) {
        Map<KbChunk, Double> score = new HashMap<>();
        for (List<KbChunk> ranking : rankings) {
            for (int i = 0; i < ranking.size(); i++) {
                score.merge(ranking.get(i), 1.0 / (RRF_K + i + 1), Double::sum);
            }
        }
        return score.entrySet().stream()
                .sorted(Map.Entry.<KbChunk, Double>comparingByValue().reversed()
                        .thenComparing(e -> e.getKey().id()))
                .limit(topK).map(Map.Entry::getKey).toList();
    }

    private List<KbChunk> semanticSearch(String query) {
        if (!embeddings.available()) {
            return List.of();
        }
        try {
            float[][] docVectors = vectors;
            if (docVectors == null) {
                docVectors = embeddings.embed(chunks.stream().map(KbChunk::indexText).toList()).toArray(float[][]::new);
                vectors = docVectors;
            }
            float[] q = embeddings.embed(List.of(query)).get(0);
            Integer[] order = new Integer[chunks.size()];
            double[] sim = new double[chunks.size()];
            for (int i = 0; i < chunks.size(); i++) {
                order[i] = i;
                sim[i] = cosine(q, docVectors[i]);
            }
            Arrays.sort(order, Comparator.comparingDouble((Integer i) -> sim[i]).reversed());
            List<KbChunk> out = new ArrayList<>();
            for (int i = 0; i < Math.min(CANDIDATES, order.length); i++) {
                out.add(chunks.get(order[i]));
            }
            return out;
        } catch (Exception e) {
            log.warn("向量检索失败，退化为 BM25: {}", e.getMessage());
            return List.of();
        }
    }

    static double cosine(float[] a, float[] b) {
        double dot = 0, na = 0, nb = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        return na == 0 || nb == 0 ? 0 : dot / Math.sqrt(na * nb);
    }

    static List<KbChunk> loadClasspath() throws IOException {
        Resource[] files = new PathMatchingResourcePatternResolver().getResources("classpath:kb/*.md");
        Arrays.sort(files, Comparator.comparing(Resource::getFilename));
        List<KbChunk> out = new ArrayList<>();
        for (Resource f : files) {
            String name = f.getFilename();
            String articleId = "KB-" + name.substring(3, 5);
            out.addAll(parse(articleId, f.getContentAsString(StandardCharsets.UTF_8)));
        }
        return out;
    }

    /** 文件格式：第一行“# 标题”，第二行“category: X”，正文按“## 小节”切块。 */
    static List<KbChunk> parse(String articleId, String markdown) {
        String[] lines = markdown.replace("\r\n", "\n").split("\n");
        String title = lines[0].replaceFirst("^#\\s*", "").trim();
        String category = lines[1].replaceFirst("^category:\\s*", "").trim();
        List<KbChunk> out = new ArrayList<>();
        String section = null;
        StringBuilder body = new StringBuilder();
        for (int i = 2; i < lines.length; i++) {
            String line = lines[i];
            if (line.startsWith("## ")) {
                if (section != null) {
                    out.add(new KbChunk(articleId + "#" + (out.size() + 1), articleId, title, category, section,
                            body.toString().trim()));
                }
                section = line.substring(3).trim();
                body.setLength(0);
            } else if (section != null) {
                body.append(line).append('\n');
            }
        }
        if (section != null) {
            out.add(new KbChunk(articleId + "#" + (out.size() + 1), articleId, title, category, section,
                    body.toString().trim()));
        }
        return out;
    }
}
