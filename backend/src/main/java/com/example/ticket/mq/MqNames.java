package com.example.ticket.mq;

/** 交换机、队列、路由键的名字集中定义，避免各处手写字符串写错。 */
public final class MqNames {
    private MqNames() {
    }

    public static final String EXCHANGE = "ticket.topic";
    public static final String RK_CREATED = "ticket.created";

    /** 同一条"工单已创建"消息广播给两个队列，各自独立消费、独立重试。 */
    public static final String Q_AI = "ticket.created.ai";
    public static final String Q_NOTIFY = "ticket.created.notify";

    /** 重试队列：消息在这里等 TTL 到期，再经死信路由回原队列。 */
    public static String retryQueue(String queue) {
        return queue + ".retry";
    }

    /** 重试次数用完的消息停在这里，等人工排查。 */
    public static final String Q_PARKING = "ticket.parking";

    public static final String HEADER_RETRY = "x-retry-count";
}
