ALTER TABLE external_order ADD COLUMN cancelled_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE external_order ADD COLUMN cancelled_by UUID;
ALTER TABLE external_order ADD COLUMN cancelled_by_name VARCHAR(120);
ALTER TABLE external_order ADD COLUMN cancellation_reason VARCHAR(500);
UPDATE external_order SET status_interno = 'separado' WHERE status_interno = 'aguardando_conferencia';
