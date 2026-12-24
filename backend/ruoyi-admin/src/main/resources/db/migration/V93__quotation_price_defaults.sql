ALTER TABLE metal_type_quote_rule
 DROP COLUMN powder_price, DROP COLUMN non_powder_price, DROP COLUMN loss_price,
 ADD COLUMN material_price DECIMAL(16,2) CHECK (material_price >= 0),
 ADD COLUMN metal_price DECIMAL(16,2) CHECK (metal_price >= 0),
 ADD COLUMN material_fee_unit VARCHAR(6) CHECK (material_fee_unit IN ('WEIGHT','PIECE')),
 ADD COLUMN shortage_fee_unit VARCHAR(6) CHECK (shortage_fee_unit IN ('WEIGHT','PIECE'));

UPDATE metal_type_quote_rule SET shortage_fee_unit='WEIGHT' WHERE shortage_price IS NOT NULL;

UPDATE metal_product p JOIN metal_type m ON m.metal_type_id=p.metal_type_id
SET p.product_type='环形靶材/环',p.product_category=CONCAT(m.name,'环形靶材/环'),
    p.dimensions=JSON_SET(p.dimensions,'$.wallThickness',CAST(CAST((CAST(p.dimensions->>'$.outerDiameter' AS DECIMAL(20,6))-CAST(p.dimensions->>'$.innerDiameter' AS DECIMAL(20,6)))/2 AS DECIMAL(20,6)) AS CHAR)),p.version=p.version+1
WHERE p.calculation_version=2 AND p.product_type='环'
  AND CAST(p.dimensions->>'$.outerDiameter' AS DECIMAL(20,6))>CAST(p.dimensions->>'$.innerDiameter' AS DECIMAL(20,6));

UPDATE metal_product p JOIN metal_type m ON m.metal_type_id=p.metal_type_id
SET p.product_type='实心杆',p.product_category=CONCAT(m.name,'实心杆'),
    p.dimensions=JSON_OBJECT('diameter',p.dimensions->>'$.outerDiameter','length',p.dimensions->>'$.length'),p.version=p.version+1
WHERE p.calculation_version=2 AND p.product_type='杆' AND CAST(p.dimensions->>'$.innerDiameter' AS DECIMAL(20,6))=0
 AND CAST(p.dimensions->>'$.outerDiameter' AS DECIMAL(20,6))>0 AND CAST(p.dimensions->>'$.length' AS DECIMAL(20,6))>0;
