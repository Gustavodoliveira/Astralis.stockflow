ALTER TABLE order_production_items ADD COLUMN warehouse_id BIGINT;
ALTER TABLE order_production_items ADD COLUMN location VARCHAR(255);
ALTER TABLE order_production_items ADD COLUMN lot_description VARCHAR(255);
ALTER TABLE order_production_items ADD COLUMN invoice VARCHAR(100);
ALTER TABLE order_production_items ADD COLUMN observations VARCHAR(2000);
ALTER TABLE order_production_items ADD COLUMN unit_cost NUMERIC(19,6);
CREATE TABLE production_stock_operation (
  item_id UUID PRIMARY KEY REFERENCES order_production_items(id),
  order_id UUID NOT NULL REFERENCES order_production(id),
  item_type VARCHAR(10) NOT NULL,
  lot_id BIGINT,
  quantity NUMERIC(19,3) NOT NULL,
  endpoint VARCHAR(200) NOT NULL,
  payload TEXT NOT NULL,
  state VARCHAR(20) NOT NULL,
  response TEXT,
  updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX production_stock_operation_order ON production_stock_operation(order_id);
