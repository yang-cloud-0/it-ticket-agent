package com.example.ticket.assist;

import java.util.List;

/** 向量化抽象：没配 Key 时不可用，检索退化为纯 BM25；测试里可以换成假实现。 */
public interface EmbeddingClient {
    boolean available();

    List<float[]> embed(List<String> texts);
}
