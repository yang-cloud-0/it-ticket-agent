package com.example.ticket.ai;

/** 大模型调用抽象：业务代码不直接依赖 Spring AI，测试时可以替换成假实现。 */
public interface LlmClient {
    String chat(String system, String user);

    boolean available();
}
