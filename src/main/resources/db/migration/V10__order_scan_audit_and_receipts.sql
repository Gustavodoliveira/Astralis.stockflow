CREATE TABLE order_lot_scan (
 id UUID PRIMARY KEY,
 order_id UUID NOT NULL REFERENCES external_order(id) ON DELETE CASCADE,
 item_id UUID NOT NULL,
 reservation_id UUID NOT NULL,
 expected_lot VARCHAR(100) NOT NULL,
 scanned_lot VARCHAR(100) NOT NULL,
 quantity INTEGER NOT NULL CHECK(quantity > 0),
 scanned_at TIMESTAMP WITH TIME ZONE NOT NULL,
 actor_id UUID NOT NULL,
 actor_name VARCHAR(120) NOT NULL,
 product_name VARCHAR(255) NOT NULL
);
CREATE INDEX idx_order_lot_scan_order ON order_lot_scan(order_id,scanned_at);
ALTER TABLE order_lot_reservation ADD COLUMN last_scan_id UUID REFERENCES order_lot_scan(id);
CREATE TABLE order_separation_receipt (
 id UUID PRIMARY KEY,
 order_id UUID NOT NULL REFERENCES external_order(id) ON DELETE CASCADE,
 created_at TIMESTAMP WITH TIME ZONE NOT NULL,
 pdf_content BYTEA NOT NULL
);
CREATE INDEX idx_order_separation_receipt_order ON order_separation_receipt(order_id,created_at);
