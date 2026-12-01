CREATE TABLE order_reservation_lock (id BIGINT PRIMARY KEY);
INSERT INTO order_reservation_lock (id) VALUES (1);

CREATE TABLE order_lot_reservation (
    id UUID DEFAULT uuid_generate_v4() PRIMARY KEY,
    item_id UUID NOT NULL REFERENCES external_order_item(id) ON DELETE CASCADE,
    external_lot_id BIGINT,
    lote VARCHAR(100) NOT NULL,
    quantity INTEGER NOT NULL CHECK (quantity > 0),
    data_validade VARCHAR(30),
    localizacao VARCHAR(255)
);
CREATE INDEX idx_order_lot_reservation_item ON order_lot_reservation(item_id);
CREATE INDEX idx_order_lot_reservation_lot ON order_lot_reservation(external_lot_id);
-- Existing assignments must also consume availability. Completed separations
-- stay reserved until stock deduction has been reconciled with the ERP.
INSERT INTO order_lot_reservation(item_id, lote, quantity, data_validade, localizacao)
SELECT i.id, i.lote, i.qtde, i.data_validade, i.localizacao
FROM external_order_item i JOIN external_order o ON o.id = i.external_order_id
WHERE o.user_id IS NOT NULL AND i.lote IS NOT NULL AND trim(i.lote) <> '' AND i.qtde > 0
  AND lower(o.status) = 'stock'
  AND lower(coalesce(o.status_interno, '')) NOT IN ('cancelado', 'cancelled');
