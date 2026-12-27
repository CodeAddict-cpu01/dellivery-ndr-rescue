-- Dellivery NDR Rescue
-- V1: Initial database schema

-- 1. Tenants

CREATE TABLE tenants (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    external_tenant_id VARCHAR(128) NOT NULL,
    name VARCHAR(150) NOT NULL,
    encrypted_api_key TEXT NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),

    CONSTRAINT uk_tenant_external_id
        UNIQUE (external_tenant_id)
);


-- 2. Shipments

CREATE TABLE shipments (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    awb VARCHAR(100) NOT NULL,
    brand VARCHAR(150),
    status VARCHAR(50) NOT NULL,
    payment_mode VARCHAR(30),
    cod_amount DECIMAL(12, 2),
    preferred_language VARCHAR(15),
    pincode VARCHAR(10),
    opted_out BOOLEAN NOT NULL DEFAULT FALSE,
    next_attempt_date DATE,
    next_attempt_slot VARCHAR(30),
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),

    CONSTRAINT fk_shipment_tenant
        FOREIGN KEY (tenant_id) REFERENCES tenants(id),

    CONSTRAINT uk_shipment_tenant_awb
        UNIQUE (tenant_id, awb),

    INDEX idx_shipment_status (tenant_id, status),
    INDEX idx_shipment_brand (tenant_id, brand)
);


-- 3. NDR events

CREATE TABLE ndr_events (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    shipment_id BIGINT NOT NULL,
    external_event_id VARCHAR(128) NOT NULL,
    reason_code VARCHAR(80) NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'OPEN',
    attempt_number INT,
    source VARCHAR(20) NOT NULL,
    occurred_at DATETIME(6),
    received_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    processed_at DATETIME(6),

    CONSTRAINT fk_ndr_shipment
        FOREIGN KEY (shipment_id) REFERENCES shipments(id),

    CONSTRAINT uk_ndr_external_event
        UNIQUE (shipment_id, external_event_id),

    INDEX idx_ndr_status (status, received_at),
    INDEX idx_ndr_reason (reason_code)
);


-- 4. Conversations

CREATE TABLE conversations (
    id CHAR(36) PRIMARY KEY,
    ndr_event_id BIGINT NOT NULL,
    language VARCHAR(15) NOT NULL DEFAULT 'en',
    state VARCHAR(50) NOT NULL DEFAULT 'NEW',
    outcome VARCHAR(50),
    human_takeover BOOLEAN NOT NULL DEFAULT FALSE,
    assigned_operator VARCHAR(100),
    reminder_count INT NOT NULL DEFAULT 0,
    reminder_at DATETIME(6),
    last_message_at DATETIME(6),
    resolved_at DATETIME(6),
    input_tokens BIGINT NOT NULL DEFAULT 0,
    output_tokens BIGINT NOT NULL DEFAULT 0,
    estimated_cost_inr DECIMAL(12, 6) NOT NULL DEFAULT 0,
    version BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),

    CONSTRAINT fk_conversation_ndr
        FOREIGN KEY (ndr_event_id) REFERENCES ndr_events(id),

    CONSTRAINT uk_conversation_ndr
        UNIQUE (ndr_event_id),

    INDEX idx_conversation_state (state),
    INDEX idx_conversation_outcome (outcome),
    INDEX idx_conversation_reminder (state, reminder_at),
    INDEX idx_conversation_created (created_at)
);


-- 5. Messages

CREATE TABLE messages (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    conversation_id CHAR(36) NOT NULL,
    sender VARCHAR(20) NOT NULL,
    masked_text TEXT NOT NULL,
    detected_language VARCHAR(15),
    detected_intent VARCHAR(50),
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),

    CONSTRAINT fk_message_conversation
        FOREIGN KEY (conversation_id) REFERENCES conversations(id),

    INDEX idx_message_conversation (
        conversation_id, created_at, id
    )
);


-- 6. Write-back operations

CREATE TABLE writeback_operations (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    conversation_id CHAR(36) NOT NULL,
    operation_type VARCHAR(50) NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    encrypted_request_payload MEDIUMTEXT NOT NULL,
    response_payload JSON,
    status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    attempt_count INT NOT NULL DEFAULT 0,
    max_attempts INT NOT NULL DEFAULT 5,
    last_http_status INT,
    last_error VARCHAR(500),
    next_retry_at DATETIME(6),
    lease_until DATETIME(6),
    completed_at DATETIME(6),
    version BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),

    CONSTRAINT fk_writeback_conversation
        FOREIGN KEY (conversation_id) REFERENCES conversations(id),

    CONSTRAINT uk_writeback_idempotency
        UNIQUE (idempotency_key),

    INDEX idx_writeback_retry (status, next_retry_at),
    INDEX idx_writeback_lease (status, lease_until),
    INDEX idx_writeback_conversation (conversation_id)
);


-- 7. Brand configurations

CREATE TABLE brand_configs (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    brand_name VARCHAR(150) NOT NULL,
    tone VARCHAR(30) NOT NULL DEFAULT 'FRIENDLY',
    default_language VARCHAR(15) NOT NULL DEFAULT 'en',
    supported_languages JSON,
    custom_instructions TEXT,
    allowed_actions JSON,
    reminder_delay_minutes INT NOT NULL DEFAULT 30,
    escalation_delay_minutes INT NOT NULL DEFAULT 30,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),

    CONSTRAINT fk_brand_tenant
        FOREIGN KEY (tenant_id) REFERENCES tenants(id),

    CONSTRAINT uk_tenant_brand
        UNIQUE (tenant_id, brand_name)
);


-- 8. Audit logs

CREATE TABLE audit_logs (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    conversation_id CHAR(36),
    actor VARCHAR(100) NOT NULL,
    action VARCHAR(100) NOT NULL,
    entity_type VARCHAR(50),
    entity_id VARCHAR(100),
    details JSON,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),

    CONSTRAINT fk_audit_tenant
        FOREIGN KEY (tenant_id) REFERENCES tenants(id),

    CONSTRAINT fk_audit_conversation
        FOREIGN KEY (conversation_id) REFERENCES conversations(id),

    INDEX idx_audit_tenant_time (tenant_id, created_at),
    INDEX idx_audit_conversation (conversation_id),
    INDEX idx_audit_action (action)
);