ALTER TABLE metal_production_execution
 DROP FOREIGN KEY fk_execution_legacy_adoption,
 DROP COLUMN legacy_adoption_operation_id;

ALTER TABLE metal_production_material_source
 DROP FOREIGN KEY fk_material_source_legacy_adoption,
 DROP COLUMN legacy_adoption_operation_id;

ALTER TABLE metal_storage_batch_slice
 DROP FOREIGN KEY fk_storage_slice_legacy_adoption,
 DROP COLUMN legacy_adoption_operation_id;
