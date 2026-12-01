ALTER TABLE order_lot_reservation
  ADD COLUMN separated_quantity INTEGER NOT NULL DEFAULT 0
    CHECK (separated_quantity >= 0 AND separated_quantity <= quantity);
ALTER TABLE external_order_item ADD COLUMN separation_note VARCHAR(500);
-- Only historical orders explicitly marked complete have confirmed picked quantities.
UPDATE order_lot_reservation SET separated_quantity = quantity
WHERE item_id IN (
  SELECT i.id FROM external_order_item i JOIN external_order o ON o.id = i.external_order_id
  WHERE lower(o.status_interno) = 'completo'
);
CREATE INDEX idx_external_order_internal_status ON external_order(status_interno);
