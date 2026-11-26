-- 用 IF NOT EXISTS 保证重复启动不报错；每个阶段只追加本阶段需要的表

CREATE TABLE IF NOT EXISTS sys_user (
    id            BIGINT PRIMARY KEY AUTO_INCREMENT,
    username      VARCHAR(32)  NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    real_name     VARCHAR(32)  NOT NULL,
    role          VARCHAR(16)  NOT NULL COMMENT 'EMPLOYEE / AGENT / ADMIN',
    skill_group   VARCHAR(16)  NULL COMMENT '坐席技能组：NETWORK / ACCOUNT / HARDWARE / SOFTWARE',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_username (username)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='用户';

CREATE TABLE IF NOT EXISTS ticket (
    id          BIGINT PRIMARY KEY AUTO_INCREMENT,
    request_id  VARCHAR(64)   NOT NULL COMMENT '前端生成的幂等键',
    title       VARCHAR(100)  NOT NULL,
    content     VARCHAR(2000) NOT NULL,
    category    VARCHAR(16)   NULL COMMENT 'NETWORK / ACCOUNT / HARDWARE / SOFTWARE / OTHER，提交时可不填',
    priority    VARCHAR(4)    NOT NULL DEFAULT 'P3' COMMENT 'P1 最高 ~ P4 最低',
    status      VARCHAR(16)   NOT NULL,
    creator_id  BIGINT        NOT NULL,
    assignee_id BIGINT        NULL,
    version     INT           NOT NULL DEFAULT 0 COMMENT '乐观锁版本号',
    created_at  DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    resolved_at DATETIME      NULL,
    sla_deadline DATETIME     NULL COMMENT '按优先级计算的处理时限',
    escalate_count INT        NOT NULL DEFAULT 0 COMMENT 'SLA 超时自动升级次数',
    ai_status   VARCHAR(8)    NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / DONE',
    ai_source   VARCHAR(8)    NULL COMMENT 'LLM 或 RULE（模型不可用 / 输出不合法 / 置信度低时回退规则）',
    ai_category VARCHAR(16)   NULL,
    ai_priority VARCHAR(4)    NULL,
    ai_assignee_id BIGINT     NULL COMMENT '推荐处理人，坐席或管理员确认后才真正指派',
    ai_confidence DECIMAL(3,2) NULL,
    ai_reason   VARCHAR(300)  NULL,
    UNIQUE KEY uk_creator_request (creator_id, request_id) COMMENT '幂等最后一道防线',
    KEY idx_creator_created (creator_id, created_at),
    KEY idx_status_created (status, created_at),
    KEY idx_ai_status (ai_status, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='工单';

CREATE TABLE IF NOT EXISTS op_log (
    id         BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id    BIGINT        NULL,
    username   VARCHAR(32)   NULL,
    action     VARCHAR(32)   NOT NULL,
    ticket_id  BIGINT        NULL,
    success    TINYINT(1)    NOT NULL,
    message    VARCHAR(500)  NULL COMMENT '失败原因',
    cost_ms    INT           NOT NULL,
    created_at DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_ticket (ticket_id, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='操作日志';

CREATE TABLE IF NOT EXISTS notification (
    id         BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id    BIGINT       NOT NULL,
    ticket_id  BIGINT       NOT NULL,
    content    VARCHAR(200) NOT NULL,
    is_read    TINYINT(1)   NOT NULL DEFAULT 0,
    created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_user (user_id, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='站内通知';
