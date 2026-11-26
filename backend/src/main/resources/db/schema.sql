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
