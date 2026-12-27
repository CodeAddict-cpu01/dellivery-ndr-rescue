CREATE TABLE customer_chat_sessions (
    session_id CHAR(36) PRIMARY KEY,
    conversation_id CHAR(36) NOT NULL,
    tenant_id BIGINT NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uk_chat_conversation UNIQUE (conversation_id),
    CONSTRAINT fk_chat_conversation FOREIGN KEY (conversation_id) REFERENCES conversations(id),
    CONSTRAINT fk_chat_tenant FOREIGN KEY (tenant_id) REFERENCES tenants(id),
    INDEX idx_chat_expiry (expires_at)
);