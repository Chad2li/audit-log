DROP TABLE IF EXISTS audit_log_extra;
DROP TABLE IF EXISTS audit_log;
DROP TABLE IF EXISTS audit_rule;
DROP TABLE IF EXISTS audit_item;
DROP TABLE IF EXISTS t_user;

CREATE TABLE t_user (
    id           BIGINT       NOT NULL,
    name         VARCHAR(64)  NOT NULL,
    phone        VARCHAR(32),
    phone_cipher VARCHAR(256),
    phone_iv     VARCHAR(64),
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE audit_log (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    event_id       VARCHAR(64)  NOT NULL,
    tenant_id      VARCHAR(64)  NOT NULL DEFAULT '',
    item_id        BIGINT       NOT NULL,
    rule_id        BIGINT       NOT NULL,
    item_code      VARCHAR(64)  NOT NULL,
    rule_code      VARCHAR(128) NOT NULL,
    module         VARCHAR(64)  NOT NULL,
    status         VARCHAR(16)  NOT NULL,
    error_type     VARCHAR(128),
    error_msg      VARCHAR(1024),
    operator_id    VARCHAR(64),
    operator_name  VARCHAR(128),
    trace_id       VARCHAR(64),
    request_id     VARCHAR(64),
    ip             VARCHAR(64),
    target_key     VARCHAR(256),
    cost_ms        INT,
    rule_revision  BIGINT,
    item_revision  BIGINT,
    created_at     DATETIME(3)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_event_id (event_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE audit_log_extra (
    event_id               VARCHAR(64)  NOT NULL,
    title                  VARCHAR(512),
    content                VARCHAR(4096),
    content_json           MEDIUMTEXT,
    content_schema_version INT          NOT NULL DEFAULT 1,
    created_at             DATETIME(3)  NOT NULL,
    PRIMARY KEY (event_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE audit_item (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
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
    created_at   DATETIME     DEFAULT CURRENT_TIMESTAMP,
    updated_at   DATETIME     DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_tenant_item_code (tenant_id, item_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE audit_rule (
    id                    BIGINT       NOT NULL AUTO_INCREMENT,
    tenant_id             VARCHAR(64)  NOT NULL DEFAULT '',
    rule_code             VARCHAR(128) NOT NULL,
    item_id               BIGINT       NOT NULL,
    priority              INT          NOT NULL DEFAULT 100,
    target_type           VARCHAR(16)  NOT NULL DEFAULT 'METHOD',
    class_pattern         VARCHAR(256),
    method_pattern        VARCHAR(128),
    annotation_pattern    VARCHAR(256),
    args_type_patterns    VARCHAR(1024),
    return_type_pattern   VARCHAR(256),
    exclude_pattern       VARCHAR(512),
    condition_spel_before VARCHAR(2048),
    condition_spel_after  VARCHAR(2048),
    collect_json          TEXT         NOT NULL,
    enabled               TINYINT      NOT NULL DEFAULT 1,
    revision              BIGINT       NOT NULL DEFAULT 0,
    deleted               TINYINT      NOT NULL DEFAULT 0,
    created_at            DATETIME     DEFAULT CURRENT_TIMESTAMP,
    updated_at            DATETIME     DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_tenant_rule_code (tenant_id, rule_code),
    KEY idx_item (item_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
