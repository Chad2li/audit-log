DROP TABLE IF EXISTS t_user;
DROP TABLE IF EXISTS t_order;
DROP TABLE IF EXISTS audit_log;
DROP TABLE IF EXISTS audit_log_extra;
DROP TABLE IF EXISTS audit_item;
DROP TABLE IF EXISTS audit_rule;

CREATE TABLE t_user (
    id           BIGINT       NOT NULL PRIMARY KEY,
    name         VARCHAR(64)  NOT NULL,
    phone        VARCHAR(32),
    phone_cipher VARCHAR(256),
    phone_iv     VARCHAR(64)
);

CREATE TABLE t_order (
    id       BIGINT        NOT NULL PRIMARY KEY,
    order_no VARCHAR(64)   NOT NULL,
    amount   DECIMAL(12,2) NOT NULL,
    status   VARCHAR(32)   NOT NULL
);

CREATE TABLE audit_log (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    event_id       VARCHAR(64)  NOT NULL,
    tenant_id      VARCHAR(64)  NOT NULL DEFAULT '',
    item_id        BIGINT       NOT NULL,
    rule_id        BIGINT       NOT NULL,
    item_code      VARCHAR(64)  NOT NULL,
    rule_code      VARCHAR(128) NOT NULL,
    module         VARCHAR(64)  NOT NULL,
    target_type    VARCHAR(16)  NOT NULL,
    status         VARCHAR(16)  NOT NULL,
    error_type     VARCHAR(128),
    error_msg      VARCHAR(1024),
    title          VARCHAR(512),
    content        VARCHAR(4096),
    operator_id    VARCHAR(64),
    operator_name  VARCHAR(128),
    trace_id       VARCHAR(64),
    request_id     VARCHAR(64),
    ip             VARCHAR(64),
    target_key_json CLOB,
    cost_ms        INT,
    rule_revision  BIGINT,
    item_revision  BIGINT,
    created_at     TIMESTAMP(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE (event_id)
);

CREATE TABLE audit_log_extra (
    event_id               VARCHAR(64)  NOT NULL PRIMARY KEY,
    content_json           CLOB,
    content_schema_version INT          NOT NULL DEFAULT 1,
    created_at             TIMESTAMP(3) NOT NULL
);

CREATE TABLE audit_item (
    id           BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    tenant_id    VARCHAR(64)  NOT NULL DEFAULT '',
    priority     INT          NOT NULL DEFAULT 100,
    item_code    VARCHAR(64)  NOT NULL,
    module       VARCHAR(64)  NOT NULL,
    title_spel   VARCHAR(1024),
    content_spel VARCHAR(4096),
    remark       VARCHAR(512),
    enabled      TINYINT      NOT NULL DEFAULT 1,
    revision     BIGINT       NOT NULL DEFAULT 0,
    deleted      TINYINT      NOT NULL DEFAULT 0,
    created_at   TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,
    updated_at   TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (tenant_id, item_code)
);

CREATE TABLE audit_rule (
    id             BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    tenant_id      VARCHAR(64)  NOT NULL DEFAULT '',
    rule_code      VARCHAR(128) NOT NULL,
    item_id        BIGINT       NOT NULL,
    priority       INT          NOT NULL DEFAULT 100,
    target_type    VARCHAR(16)  NOT NULL,
    condition_json CLOB         NOT NULL,
    collect_json   CLOB         NOT NULL,
    enabled        TINYINT      NOT NULL DEFAULT 1,
    revision       BIGINT       NOT NULL DEFAULT 0,
    deleted        TINYINT      NOT NULL DEFAULT 0,
    created_at     TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,
    updated_at     TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (tenant_id, rule_code)
);
