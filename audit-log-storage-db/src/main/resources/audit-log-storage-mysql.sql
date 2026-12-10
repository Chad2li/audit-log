CREATE TABLE IF NOT EXISTS audit_log (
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
);

CREATE TABLE IF NOT EXISTS audit_log_extra (
    event_id               VARCHAR(64)  NOT NULL,
    title                  VARCHAR(512),
    content                VARCHAR(4096),
    content_json           MEDIUMTEXT,
    content_schema_version INT          NOT NULL DEFAULT 1,
    created_at             DATETIME(3)  NOT NULL,
    PRIMARY KEY (event_id)
);
