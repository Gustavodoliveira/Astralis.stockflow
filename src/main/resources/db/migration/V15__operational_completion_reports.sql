CREATE TABLE operational_completion (
 id UUID PRIMARY KEY,
 event_type VARCHAR(20) NOT NULL CHECK (event_type IN ('PRODUCTION','ORDER')),
 subject_id UUID NOT NULL,
 completed_at TIMESTAMP WITH TIME ZONE,
 completed_day DATE NOT NULL,
 picker_id UUID,
 picker_name VARCHAR(150),
 with_shortage BOOLEAN,
 source VARCHAR(30) NOT NULL,
 UNIQUE(event_type,subject_id)
);
CREATE INDEX operational_completion_day ON operational_completion(completed_day,event_type);
CREATE INDEX operational_completion_picker ON operational_completion(picker_id,completed_day);

-- First generated receipt is evidence of separation, even after billing/cancellation.
-- Previous picker assignments are not available: do not guess their authorship from today's assignment.
INSERT INTO operational_completion(id,event_type,subject_id,completed_at,completed_day,picker_name,source)
SELECT uuid_generate_v4(),'ORDER',order_id,MIN(created_at),
 CAST(MIN(created_at) AT TIME ZONE 'America/Sao_Paulo' AS DATE),'Não identificado (histórico)','LEGACY_RECEIPT'
FROM order_separation_receipt GROUP BY order_id;

-- Only completed productions with confirmed stock operations have a recoverable integration timestamp.
INSERT INTO operational_completion(id,event_type,subject_id,completed_at,completed_day,source)
SELECT uuid_generate_v4(),'PRODUCTION',p.id,MAX(s.updated_at),
 CAST(MAX(s.updated_at) AT TIME ZONE 'America/Sao_Paulo' AS DATE),'LEGACY_INTEGRATION'
FROM order_production p JOIN production_stock_operation s ON s.order_id=p.id
WHERE p.production_status='COMPLETED'
GROUP BY p.id
HAVING SUM(CASE WHEN s.state<>'SUCCEEDED' THEN 1 ELSE 0 END)=0;

-- Other historical completed productions can use their explicitly declared completion date.
-- No timestamp is invented and updated_at is never treated as completion time.
INSERT INTO operational_completion(id,event_type,subject_id,completed_day,source)
SELECT uuid_generate_v4(),'PRODUCTION',p.id,p.completed_on,'LEGACY_DECLARED_DATE'
FROM order_production p
WHERE p.production_status='COMPLETED' AND p.completed_on IS NOT NULL
AND NOT EXISTS (SELECT 1 FROM operational_completion e WHERE e.event_type='PRODUCTION' AND e.subject_id=p.id);
