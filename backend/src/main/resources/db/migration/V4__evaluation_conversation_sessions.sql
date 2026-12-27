CREATE TABLE eval_conversation_sessions (
    session_id VARCHAR(36) NOT NULL,
    conversation_id VARCHAR(36) NOT NULL,
    tenant_id BIGINT NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (session_id),
    UNIQUE KEY uq_eval_session_conversation (conversation_id)
);