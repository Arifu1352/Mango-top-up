-- MANGO BD TOP UP schema (PostgreSQL)

CREATE TABLE admins (
	id SERIAL NOT NULL, 
	email VARCHAR(255) NOT NULL, 
	password_hash VARCHAR(255) NOT NULL, 
	role VARCHAR(32), 
	is_active BOOLEAN, 
	created_at TIMESTAMP WITHOUT TIME ZONE, 
	PRIMARY KEY (id), 
	UNIQUE (email)
);

CREATE TABLE audit_logs (
	id SERIAL NOT NULL, 
	actor VARCHAR(255), 
	action VARCHAR(80) NOT NULL, 
	target VARCHAR(120), 
	meta JSON, 
	ip VARCHAR(64), 
	created_at TIMESTAMP WITHOUT TIME ZONE, 
	PRIMARY KEY (id)
);

CREATE TABLE products (
	id SERIAL NOT NULL, 
	category VARCHAR(64) NOT NULL, 
	name VARCHAR(160) NOT NULL, 
	selling_price NUMERIC(12, 2) NOT NULL, 
	enabled BOOLEAN, 
	created_at TIMESTAMP WITHOUT TIME ZONE, 
	PRIMARY KEY (id)
);

CREATE TABLE settings (
	key VARCHAR(80) NOT NULL, 
	value TEXT, 
	PRIMARY KEY (key)
);

CREATE TABLE suppliers (
	id SERIAL NOT NULL, 
	name VARCHAR(120) NOT NULL, 
	base_url VARCHAR(500) NOT NULL, 
	auth_type VARCHAR(32), 
	credentials_enc TEXT, 
	webhook_secret_enc TEXT, 
	webhook_header VARCHAR(64), 
	enabled BOOLEAN, 
	priority INTEGER, 
	timeout_s FLOAT, 
	max_retries INTEGER, 
	balance_cache NUMERIC(12, 2), 
	created_at TIMESTAMP WITHOUT TIME ZONE, 
	PRIMARY KEY (id), 
	UNIQUE (name)
);

CREATE TABLE users (
	id SERIAL NOT NULL, 
	email VARCHAR(255) NOT NULL, 
	phone VARCHAR(32), 
	name VARCHAR(120), 
	password_hash VARCHAR(255) NOT NULL, 
	is_active BOOLEAN, 
	created_at TIMESTAMP WITHOUT TIME ZONE, 
	PRIMARY KEY (id), 
	UNIQUE (email)
);

CREATE TABLE api_configs (
	id SERIAL NOT NULL, 
	supplier_id INTEGER NOT NULL, 
	kind VARCHAR(32) NOT NULL, 
	method VARCHAR(8), 
	path VARCHAR(500) NOT NULL, 
	headers JSON, 
	body_template JSON, 
	response_map JSON, 
	error_map JSON, 
	enabled BOOLEAN, 
	PRIMARY KEY (id), 
	UNIQUE (supplier_id, kind), 
	FOREIGN KEY(supplier_id) REFERENCES suppliers (id)
);

CREATE TABLE api_logs (
	id SERIAL NOT NULL, 
	supplier_id INTEGER, 
	kind VARCHAR(32), 
	method VARCHAR(8), 
	url VARCHAR(500), 
	status_code INTEGER, 
	duration_ms INTEGER, 
	outcome VARCHAR(16), 
	error VARCHAR(255), 
	created_at TIMESTAMP WITHOUT TIME ZONE, 
	PRIMARY KEY (id), 
	FOREIGN KEY(supplier_id) REFERENCES suppliers (id)
);

CREATE TABLE orders (
	id SERIAL NOT NULL, 
	user_id INTEGER NOT NULL, 
	product_id INTEGER NOT NULL, 
	player_uid VARCHAR(64) NOT NULL, 
	server_id VARCHAR(64), 
	amount NUMERIC(12, 2) NOT NULL, 
	cost NUMERIC(12, 2), 
	status VARCHAR(24), 
	idempotency_key VARCHAR(120) NOT NULL, 
	failure_reason VARCHAR(255), 
	created_at TIMESTAMP WITHOUT TIME ZONE, 
	updated_at TIMESTAMP WITHOUT TIME ZONE, 
	PRIMARY KEY (id), 
	FOREIGN KEY(user_id) REFERENCES users (id), 
	FOREIGN KEY(product_id) REFERENCES products (id), 
	UNIQUE (idempotency_key)
);

CREATE TABLE product_mappings (
	id SERIAL NOT NULL, 
	product_id INTEGER NOT NULL, 
	supplier_id INTEGER NOT NULL, 
	supplier_product_id VARCHAR(120) NOT NULL, 
	purchase_price NUMERIC(12, 2), 
	enabled BOOLEAN, 
	PRIMARY KEY (id), 
	UNIQUE (product_id, supplier_id), 
	FOREIGN KEY(product_id) REFERENCES products (id), 
	FOREIGN KEY(supplier_id) REFERENCES suppliers (id)
);

CREATE TABLE wallets (
	id SERIAL NOT NULL, 
	user_id INTEGER NOT NULL, 
	balance NUMERIC(12, 2) NOT NULL, 
	PRIMARY KEY (id), 
	UNIQUE (user_id), 
	FOREIGN KEY(user_id) REFERENCES users (id)
);

CREATE TABLE webhooks (
	id SERIAL NOT NULL, 
	supplier_id INTEGER NOT NULL, 
	event_id VARCHAR(160) NOT NULL, 
	payload JSON, 
	processed BOOLEAN, 
	created_at TIMESTAMP WITHOUT TIME ZONE, 
	PRIMARY KEY (id), 
	UNIQUE (supplier_id, event_id), 
	FOREIGN KEY(supplier_id) REFERENCES suppliers (id)
);

CREATE TABLE supplier_orders (
	id SERIAL NOT NULL, 
	order_id INTEGER NOT NULL, 
	supplier_id INTEGER NOT NULL, 
	idempotency_key VARCHAR(160) NOT NULL, 
	supplier_order_id VARCHAR(160), 
	status VARCHAR(16), 
	error VARCHAR(255), 
	created_at TIMESTAMP WITHOUT TIME ZONE, 
	PRIMARY KEY (id), 
	FOREIGN KEY(order_id) REFERENCES orders (id), 
	FOREIGN KEY(supplier_id) REFERENCES suppliers (id), 
	UNIQUE (idempotency_key)
);

CREATE TABLE transactions (
	id SERIAL NOT NULL, 
	user_id INTEGER NOT NULL, 
	order_id INTEGER, 
	kind VARCHAR(16) NOT NULL, 
	method VARCHAR(16), 
	amount NUMERIC(12, 2) NOT NULL, 
	trx_id VARCHAR(64), 
	sender VARCHAR(32), 
	status VARCHAR(16), 
	created_at TIMESTAMP WITHOUT TIME ZONE, 
	PRIMARY KEY (id), 
	FOREIGN KEY(user_id) REFERENCES users (id), 
	FOREIGN KEY(order_id) REFERENCES orders (id), 
	UNIQUE (trx_id)
);
