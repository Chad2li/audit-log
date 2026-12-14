DROP TABLE IF EXISTS audit_log_extra;
DROP TABLE IF EXISTS audit_log;
DROP TABLE IF EXISTS audit_rule;
DROP TABLE IF EXISTS audit_item;
DROP TABLE IF EXISTS t_user;
DROP TABLE IF EXISTS t_order;

CREATE TABLE t_user (
    id           BIGINT       NOT NULL,
    name         VARCHAR(64)  NOT NULL,
    phone        VARCHAR(32),
    phone_cipher VARCHAR(256),
    phone_iv     VARCHAR(64),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE t_order (
    id       BIGINT        NOT NULL,
    order_no VARCHAR(64)   NOT NULL,
    amount   DECIMAL(12,2) NOT NULL,
    status   VARCHAR(32)   NOT NULL,
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE audit_log (
    id             BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    event_id       VARCHAR(64)  NOT NULL COMMENT '事件唯一标识',
    tenant_id      VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '租户，空串为默认租户',
    item_id        BIGINT       NOT NULL COMMENT '审计项',
    rule_id        BIGINT       NOT NULL COMMENT '审计规则',
    item_code      VARCHAR(64)  NOT NULL COMMENT '审计项编码',
    rule_code      VARCHAR(128) NOT NULL COMMENT '规则编码',
    module         VARCHAR(64)  NOT NULL COMMENT '业务模块',
    target_type    VARCHAR(16)  NOT NULL COMMENT '规则类型：METHOD/DB',
    status         VARCHAR(16)  NOT NULL COMMENT '状态：SUCCESS/FAILED/ROLLED_BACK',
    error_type     VARCHAR(128) COMMENT '异常类型',
    error_msg      VARCHAR(1024) COMMENT '异常信息',
    title          VARCHAR(512) COMMENT '日志标题',
    content        VARCHAR(4096) COMMENT '日志内容',
    operator_id    VARCHAR(64) COMMENT '操作人标识',
    operator_name  VARCHAR(128) COMMENT '操作人名称',
    trace_id       VARCHAR(64) COMMENT '链路标识',
    request_id     VARCHAR(64) COMMENT '请求标识',
    ip             VARCHAR(64) COMMENT '来源 IP',
    target_key_json TEXT       COMMENT '业务主键完整对象，如 {"id":42,"user_code":"U001"}',
    cost_ms        INT COMMENT '耗时（毫秒）',
    rule_revision  BIGINT COMMENT '规则版本',
    item_revision  BIGINT COMMENT '审计项版本',
    created_at     DATETIME(3)  NOT NULL COMMENT '创建时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_event_id (event_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='审计日志主表';

CREATE TABLE audit_log_extra (
    event_id               VARCHAR(64)  NOT NULL COMMENT '事件唯一标识',
    content_json           MEDIUMTEXT COMMENT '结构化日志内容',
    content_schema_version INT          NOT NULL DEFAULT 1 COMMENT '内容结构版本：METHOD=1，DB=2',
    created_at             DATETIME(3)  NOT NULL COMMENT '创建时间',
    PRIMARY KEY (event_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='审计日志扩展内容';

CREATE TABLE audit_item (
    id           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    tenant_id    VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '租户，空串为默认租户',
    priority     INT          NOT NULL DEFAULT 100 COMMENT '审计项优先级，值小优先',
    item_code    VARCHAR(64)  NOT NULL COMMENT '审计项编码，租户内唯一',
    module       VARCHAR(64)  NOT NULL COMMENT '业务模块',
    title_spel   VARCHAR(1024) COMMENT '标题 SpEL 模板',
    content_spel VARCHAR(4096) COMMENT '内容 SpEL 模板',
    remark       VARCHAR(512) COMMENT '备注',
    enabled      TINYINT      NOT NULL DEFAULT 1 COMMENT '是否启用',
    revision     BIGINT       NOT NULL DEFAULT 0 COMMENT '配置版本',
    deleted      TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除',
    created_at   DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at   DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_tenant_item_code (tenant_id, item_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='审计项';

CREATE TABLE audit_rule (
    id             BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    tenant_id      VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '租户，空串为默认租户',
    rule_code      VARCHAR(128) NOT NULL COMMENT '规则编码，租户内唯一',
    item_id        BIGINT       NOT NULL COMMENT '所属审计项',
    priority       INT          NOT NULL DEFAULT 100 COMMENT '同 item 下值小优先',
    target_type    VARCHAR(16)  NOT NULL COMMENT '规则类型：METHOD=代码拦截，DB=表拦截',
    condition_json TEXT         NOT NULL COMMENT '匹配条件：METHOD 为方法匹配与执行后 condition；DB 为表名、操作与行级 condition',
    collect_json   TEXT         NOT NULL COMMENT '采集配置：METHOD 为业务字段采集与可选 targetKeys；DB 为 includeColumns/ignoreColumns/primaryKey/maxRows/targetKeys',
    enabled        TINYINT      NOT NULL DEFAULT 1 COMMENT '是否启用',
    revision       BIGINT       NOT NULL DEFAULT 0 COMMENT '配置版本',
    deleted        TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除',
    created_at     DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at     DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_tenant_rule_code (tenant_id, rule_code),
    KEY idx_item (item_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='审计规则';
