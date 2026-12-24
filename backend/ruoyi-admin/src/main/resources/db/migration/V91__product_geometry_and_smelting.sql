ALTER TABLE metal_product DROP CHECK chk_product_type,
 ADD CONSTRAINT chk_product_type CHECK (
 (calculation_version=1 AND product_type IN ('坩埚弧底','坩埚平底','坩埚梯形','环','杆实心','杆空心'))
 OR (calculation_version=2 AND product_type IN ('平底坩埚', '梯形坩埚', '弧底坩埚', '方形坩埚', '实心杆', '空心管', '圆形靶材', '方形靶材/方形盖', '环形靶材/环', '销子', '后热器/模具', '环', '杆', '梯形', '弧底', '靶', '方形盖')));
ALTER TABLE metal_product_type DROP CHECK chk_product_type_formula,
 ADD CONSTRAINT chk_product_type_formula CHECK (BINARY name IN ('平底坩埚', '梯形坩埚', '弧底坩埚', '方形坩埚', '实心杆', '空心管', '圆形靶材', '方形靶材/方形盖', '环形靶材/环', '销子', '后热器/模具', '环', '杆', '梯形', '弧底', '靶', '方形盖'));
ALTER TABLE metal_process_type DROP CHECK chk_builtin_process_type;
UPDATE metal_process_type SET type_name='熔锭',version=version+1 WHERE type_name='融定';
UPDATE metal_process SET process_name='熔锭',version=version+1 WHERE process_name='融定';
ALTER TABLE metal_process_type ADD CONSTRAINT chk_builtin_process_type CHECK (builtin_code IS NULL OR
 (factory_id IS NOT NULL AND ((builtin_code='ACID_WASH' AND type_name='酸洗') OR (builtin_code='SMELTING' AND type_name='熔锭'))));
