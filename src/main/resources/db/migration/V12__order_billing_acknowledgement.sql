ALTER TABLE external_order ADD COLUMN billed_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE external_order ADD COLUMN billed_by UUID;
ALTER TABLE external_order ADD COLUMN billed_by_name VARCHAR(120);
-- Reservation rows stay as audit history. Availability ignores billed orders.
