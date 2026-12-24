import assert from 'node:assert/strict'
import {mkdirSync, writeFileSync} from 'node:fs'
import {join} from 'node:path'
import {assertRegisteredIsolation} from './isolated-test-environment.mjs'
import {sql} from './local-test-client.mjs'

assertRegisteredIsolation()
assert.equal(process.env.TEST_DB_SCHEMA, 'audit_bulk_20261023')
assert.equal(sql('SELECT CONCAT(@@port, CHAR(47), DATABASE())'), '3323/audit_bulk_20261023')
const out = process.env.TEST_BULK_ARTIFACT_DIR
assert(out, 'Set TEST_BULK_ARTIFACT_DIR for the manifest and timings')

// Using one connection keeps all catalog rows, warning sources and dashboard orders atomic.
sql(`
START TRANSACTION;
SELECT user_id INTO @actor FROM sys_user WHERE user_id=1 FOR UPDATE;
SET @fresh=NOT EXISTS(SELECT 1 FROM metal_factory WHERE factory_name='Perf_F_00001');
CREATE TEMPORARY TABLE nums(n INT PRIMARY KEY) WITH digits(n) AS (SELECT 0 UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4 UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9) SELECT 1+a.n+10*b.n+100*c.n+1000*d.n AS n FROM digits a,digits b,digits c,digits d WHERE @fresh;
INSERT INTO metal_factory(factory_name,area,address) SELECT CONCAT('Perf_F_',LPAD(n,5,'0')),1,'隔离性能测试' FROM nums;
SET @f=(SELECT factory_id FROM metal_factory WHERE factory_name='Perf_F_00001');
INSERT INTO metal_type(factory_id,name) SELECT @f,'性能金属' WHERE @fresh;
SET @metal=(SELECT metal_type_id FROM metal_type WHERE factory_id=@f AND name='性能金属');
INSERT INTO metal_process(factory_id,process_name) SELECT @f,CONCAT('Perf_Process_',n) FROM nums;
INSERT INTO metal_product(factory_id,metal_type_id,product_code,product_name,product_category,product_type,calculation_version,dimensions,unit)
 SELECT @f,@metal,CONCAT('PERF_P_',n),CONCAT('性能产品',n),'杆','杆',2,JSON_OBJECT('outerDiameter','2','innerDiameter','0','length','1'),'件' FROM nums;
INSERT INTO metal_material(factory_id,metal_type_id,material_code,material_name,material_type,material_form,measurement_mode)
 SELECT @f,@metal,CONCAT('PERF_M_',n),CONCAT('性能物料',n),'金属料','METAL','WEIGHT' FROM nums;
INSERT INTO metal_production_line(factory_id,production_line_code,production_line_name)
 SELECT @f,CONCAT('PERF_L_',n),CONCAT('性能产线',n) FROM nums;
INSERT INTO metal_line_product(production_line_id,product_id)
 SELECT l.production_line_id,p.product_id FROM metal_product p JOIN metal_production_line l
 ON l.factory_id=p.factory_id AND l.production_line_code=CONCAT('PERF_L_',SUBSTRING(p.product_code,8))
 WHERE p.factory_id=@f AND NOT EXISTS(SELECT 1 FROM metal_line_product lp WHERE lp.production_line_id=l.production_line_id AND lp.product_id=p.product_id);
INSERT INTO metal_product_process(product_id,process_id,sequence_no,theoretical_loss,measurement_mode,loss_unit,output_category)
 SELECT p.product_id,s.process_id,1,1,'PIECE','PERCENT','PRODUCT' FROM metal_product p JOIN metal_process s
 ON s.factory_id=p.factory_id AND s.process_name=CONCAT('Perf_Process_',SUBSTRING(p.product_code,8))
 WHERE p.factory_id=@f AND NOT EXISTS(SELECT 1 FROM metal_product_process pp WHERE pp.product_id=p.product_id AND pp.sequence_no=1);
SET @line=(SELECT production_line_id FROM metal_production_line WHERE factory_id=@f AND production_line_code='PERF_L_1');
SET @prod=(SELECT product_id FROM metal_product WHERE factory_id=@f AND product_code='PERF_P_1');
SET @proc=(SELECT process_id FROM metal_process WHERE factory_id=@f AND process_name='Perf_Process_1');
INSERT INTO metal_production_order(order_no,factory_id,production_line_id,owner_id,processing_type,order_date,factory_name,line_name,owner_name,request_id,request_actor,request_hash,create_by,creator_name)
 SELECT CONCAT('PERF-PO-',n),@f,@line,@actor,'DIRECT_CUSTOM',CURRENT_DATE,'Perf_F_00001','性能产线1','性能验收',UUID(),@actor,SHA2(CONCAT('perf-',n),256),'1','性能验收' FROM nums WHERE n<=1000;
INSERT INTO metal_production_order_item(order_id,sequence_no,product_id,quantity,product_snapshot)
 SELECT o.id,1,@prod,1,JSON_OBJECT('id',CAST(@prod AS CHAR),'name','性能产品1') FROM metal_production_order o WHERE @fresh AND o.factory_id=@f;
-- Warnings still reference reports and batches by foreign key.
INSERT INTO metal_work_order(order_no,request_id,request_actor,request_hash,customer,factory_id,owner_id,factory_name,line_name,owner_name,order_date,create_by,creator_name,update_by)
 SELECT 'PERF-WARNING-SOURCE',UUID(),@actor,SHA2('PERF-WARNING-SOURCE',256),'性能客户',@f,@actor,'Perf_F_00001','性能产线1','性能验收',CURRENT_DATE,'1','性能验收','1' WHERE @fresh;
SET @wo=(SELECT work_order_id FROM metal_work_order WHERE order_no='PERF-WARNING-SOURCE');
INSERT INTO metal_work_order_item(work_order_id,sequence_no,product_id,quantity,product_snapshot)
 SELECT @wo,1,@prod,1000,JSON_OBJECT('name','性能产品1') WHERE @fresh;
SET @item=(SELECT item_id FROM metal_work_order_item WHERE work_order_id=@wo AND sequence_no=1);
INSERT INTO metal_process_batch(request_id,request_hash,request_actor,factory_id,work_order_id,item_id,process_id,sequence_no,planned_quantity,completed_quantity,status)
 SELECT UUID(),SHA2(CONCAT('warning-',n),256),@actor,@f,@wo,@item,@proc,1,1,1,'SETTLED' FROM nums WHERE n<=1000;
INSERT INTO metal_work_report(batch_id,factory_id,item_id,process_id,completed_quantity,issued_weight,returned_weight,loss_weight,average_loss,theoretical_loss,tolerance,threshold_value,status,net_input_weight,loss_rate_percent)
 SELECT batch_id,@f,@item,@proc,1,100,0,2,2,1,0,1,'ABNORMAL',100,2 FROM metal_process_batch WHERE @fresh AND work_order_id=@wo;
INSERT INTO metal_warning_record(report_id,factory_id,process_name,product_category,order_no,threshold_value,theoretical_loss,average_loss,status,loss_unit,loss_rate_percent,loss_rate_denominator_weight)
 SELECT report_id,@f,'Perf_Process_1','杆','PERF-WARNING-SOURCE',1,1,2,'PENDING','PERCENT',2,100 FROM metal_work_report WHERE @fresh AND factory_id=@f;
COMMIT;`)

// Refresh cardinality estimates after the bulk insert, before timing the read paths.
sql('ANALYZE TABLE metal_factory,metal_product,metal_process,metal_material,metal_line_product,metal_product_process,metal_production_line,metal_production_order,metal_production_order_item,metal_warning_record,metal_work_report')
const factoryId = sql("SELECT factory_id FROM metal_factory WHERE factory_name='Perf_F_00001' AND del_flag='0'")
assert.match(factoryId, /^\d+$/)
const count = (table, where) => Number(sql(`SELECT COUNT(*) FROM ${table} WHERE ${where}`))
const factory = `factory_id=${factoryId}`
const pages = {
  factory: count('metal_factory', "del_flag='0'"),
  product: count('metal_product', factory+" AND del_flag='0'"),
  'production-line': count('metal_production_line', factory),
  material: count('metal_material', factory+" AND del_flag='0'"),
  process: count('metal_process', factory+" AND del_flag='0'"),
  'warning-record': count('metal_warning_record', "del_flag='0'")
}
for(const [name,total] of Object.entries(pages)) assert(total >= (name==='warning-record'?1000:10000),name+' seed incomplete')
const dashboardWorkOrders = count('metal_production_order','deleted=0')
assert.equal(count('metal_production_order',factory+' AND deleted=0'),1000)
mkdirSync(out,{recursive:true})
writeFileSync(join(out,'expected.json'),JSON.stringify({pages,factoryId,factoryName:'Perf_F_00001',dashboardWorkOrders},null,2))
console.log('Isolated bulk seed verified',pages)
