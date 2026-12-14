CREATE TABLE IF NOT EXISTS audit_item (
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
) COMMENT='审计项';

CREATE TABLE IF NOT EXISTS audit_rule (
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
) COMMENT='审计规则';
