ALTER TABLE metal_production_order_item
  ADD COLUMN production_line_id BIGINT NULL,
  ADD COLUMN line_name VARCHAR(100) NULL,
  ADD INDEX idx_production_order_item_line (production_line_id,order_id);

UPDATE metal_production_order_item i
JOIN metal_production_order o ON o.id=i.order_id
SET i.production_line_id=o.production_line_id, i.line_name=o.line_name;

ALTER TABLE metal_production_order MODIFY line_name TEXT NOT NULL;
