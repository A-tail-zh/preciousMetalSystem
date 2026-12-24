ALTER TABLE metal_product_process
 ALTER COLUMN loss_unit SET DEFAULT 'PERCENT',
 ADD CONSTRAINT chk_product_loss_percent CHECK (loss_unit = 'PERCENT');

ALTER TABLE metal_work_order_step
 ALTER COLUMN loss_unit SET DEFAULT 'PERCENT',
 ADD CONSTRAINT chk_step_loss_percent CHECK (loss_unit = 'PERCENT');

ALTER TABLE metal_work_report
 ALTER COLUMN loss_unit SET DEFAULT 'PERCENT',
 ADD CONSTRAINT chk_report_loss_percent CHECK (loss_unit = 'PERCENT');

ALTER TABLE metal_warning_record
 ALTER COLUMN loss_unit SET DEFAULT 'PERCENT',
 ADD CONSTRAINT chk_warning_loss_percent CHECK (loss_unit = 'PERCENT');
