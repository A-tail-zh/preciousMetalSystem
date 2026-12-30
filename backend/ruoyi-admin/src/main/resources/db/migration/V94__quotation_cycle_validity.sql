ALTER TABLE metal_saved_quotation
 ADD COLUMN production_cycle VARCHAR(100) NOT NULL DEFAULT '30个工作日' COMMENT '所需加工周期',
 ADD COLUMN metal_price_validity VARCHAR(100) NOT NULL DEFAULT '24小时' COMMENT '金属报价时效';
