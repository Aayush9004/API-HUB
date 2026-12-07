CREATE TABLE accounts (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    email VARCHAR(254) NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    role VARCHAR(16) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE TABLE listings (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    provider_id BIGINT NOT NULL,
    slug VARCHAR(80) NOT NULL UNIQUE,
    name VARCHAR(120) NOT NULL,
    description VARCHAR(2000) NOT NULL,
    origin VARCHAR(512) NOT NULL,
    documentation TEXT NOT NULL,
    published BOOLEAN NOT NULL DEFAULT FALSE,
    FOREIGN KEY (provider_id) REFERENCES accounts(id)
);
CREATE TABLE endpoints (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    api_id BIGINT NOT NULL,
    method VARCHAR(8) NOT NULL,
    path VARCHAR(255) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    parameters TEXT NOT NULL,
    sample_request TEXT NOT NULL,
    sample_response TEXT NOT NULL,
    UNIQUE (api_id, method, path),
    FOREIGN KEY (api_id) REFERENCES listings(id)
);
CREATE TABLE plans (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    api_id BIGINT NOT NULL,
    name VARCHAR(80) NOT NULL,
    monthly_quota INT NOT NULL CHECK (monthly_quota > 0),
    per_minute INT NOT NULL CHECK (per_minute > 0),
    price_paise INT NOT NULL CHECK (price_paise >= 0),
    UNIQUE (api_id, name),
    UNIQUE (api_id, id),
    FOREIGN KEY (api_id) REFERENCES listings(id)
);
CREATE TABLE subscriptions (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    consumer_id BIGINT NOT NULL,
    api_id BIGINT NOT NULL,
    plan_id BIGINT NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    payment VARCHAR(16) NOT NULL,
    active_consumer_id BIGINT GENERATED ALWAYS AS (CASE WHEN active THEN consumer_id END) STORED,
    UNIQUE (api_id, active_consumer_id),
    FOREIGN KEY (consumer_id) REFERENCES accounts(id),
    FOREIGN KEY (api_id, plan_id) REFERENCES plans(api_id, id)
);
CREATE TABLE api_keys (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    subscription_id BIGINT NOT NULL,
    key_hash CHAR(64) NOT NULL UNIQUE,
    display_prefix VARCHAR(16) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    revoked_at TIMESTAMP(6) NULL,
    FOREIGN KEY (subscription_id) REFERENCES subscriptions(id)
);
CREATE TABLE usage_events (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    api_id BIGINT NOT NULL,
    endpoint_id BIGINT NOT NULL,
    subscription_id BIGINT NOT NULL,
    status INT NOT NULL,
    occurred_at TIMESTAMP(6) NOT NULL,
    upstream_ms BIGINT NOT NULL,
    INDEX (api_id, id),
    INDEX (subscription_id, id),
    FOREIGN KEY (api_id) REFERENCES listings(id),
    FOREIGN KEY (endpoint_id) REFERENCES endpoints(id),
    FOREIGN KEY (subscription_id) REFERENCES subscriptions(id)
);
