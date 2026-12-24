package com.ruoyi.metal.service;

import java.math.*;
import java.sql.Statement;
import java.util.*;
import com.alibaba.fastjson2.JSON;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.metal.security.FactoryScope;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Execution facts reference the warehouse ledger. */
@Service
public class ProductionExecutionService {
 private final JdbcTemplate jdbc;private final FactoryScope scope;
 public ProductionExecutionService(JdbcTemplate jdbc,FactoryScope scope){this.jdbc=jdbc;this.scope=scope;}
 private void allow(String permission){if(!scope.isAdmin()&&!SecurityUtils.hasPermi(permission))throw new ServiceException("没有生产流转操作权限",403);}
 private Map<String,Object> one(String sql,Object... args){var rows=jdbc.queryForList(ProductionBatchMaterialService.currentRead(sql),args);if(rows.isEmpty())throw new ServiceException("记录不存在或不属于当前工厂",404);return rows.get(0);}
 private Map<String,Object> order(long id,long f,boolean lock){return one("SELECT * FROM metal_production_order WHERE id=? AND factory_id=? AND deleted=0"+(lock?" FOR UPDATE":""),id,f);}
 private Map<String,Object> execution(long id,long f,boolean lock){return one("SELECT e.*,s.sequence_no,s.process_id,s.process_name,s.semantic_code,s.output_category,s.output_form,s.output_material_id,s.measurement_mode,i.product_id,i.quantity planned_total FROM metal_production_execution e JOIN metal_production_order_step s ON s.id=e.order_step_id JOIN metal_production_order_item i ON i.id=e.order_item_id WHERE e.id=? AND e.factory_id=?"+(lock?" FOR UPDATE":""),id,f);}
 static Long id(Object v){return StorageConfigurationService.id(v);}
 static long number(Object value) {
  return value == null ? 0 : integer(value, "件数或标识须为整数");
 }
 private static long integer(Object value, String message) {
  String input = value.toString().strip();
  if (!input.matches("[+-]?[0-9]+(?:[.]0+)?")) {
   throw new ServiceException(message, 400);
  }
  BigDecimal quantity = new BigDecimal(input);
  if (quantity.compareTo(BigDecimal.valueOf(Long.MIN_VALUE)) < 0
      || quantity.compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) > 0) {
   throw new ServiceException(message, 400);
  }
  return quantity.longValueExact();
 }
 static BigDecimal amount(Object v){return v==null?BigDecimal.ZERO.setScale(2):new BigDecimal(v.toString()).setScale(2,RoundingMode.UNNECESSARY);}
 private static String text(Object v){return Objects.toString(v,"");}
 private long insert(String sql,Object... args){var key=new GeneratedKeyHolder();jdbc.update(c->{var s=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);for(int i=0;i<args.length;i++)s.setObject(i+1,args[i]);return s;},key);return Objects.requireNonNull(key.getKey()).longValue();}
 private void version(Map<String,Object> row,Object version){if(version==null||!text(row.get("version")).equals(text(version)))throw new ServiceException("记录已变化，请刷新核对",409);}
 private void active(Map<String,Object> order){if(number(order.get("flow_version"))==0)throw new ServiceException("历史工单未配置真实流转，请编辑补齐客户和产品工序后保存",409);requireUnfinishedOrder(text(order.get("status")));}
 static void requireUnfinishedOrder(String status){if(Set.of("COMPLETED","EXCEPTION_COMPLETED").contains(status))throw new ServiceException("工单已完工，请重新选择",409);}
 private void person(long person,long f){if(jdbc.queryForObject("SELECT COUNT(*) FROM sys_user WHERE user_id=? AND factory_id=? AND status='0' AND del_flag='0'",Integer.class,person,f)!=1)throw new ServiceException("请选择本厂启用人员",400);}
 private String fingerprint(Object v){return StorageSupport.hash(v);}
 private void processor(long person,long factory){person(person,factory);if(!StorageSupport.personCan(jdbc,person,factory,"metal:warehouse-order:receive"))throw new ServiceException("加工人员须具备生产领料复验权限，请重新选择",400);}
 static String unusedReason(Map<String,Object> e,boolean history,List<Map<String,Object>> documents){
  if(!"OPEN".equals(text(e.get("status"))))return "仅未开始的开放批次可编辑或取消";
  if(history||List.of("inputWeight","outputWeight","returnedWeight","recoveredWeight","carryInWeight","carryOutWeight").stream().anyMatch(k->amount(e.get(k)).signum()!=0))return "批次已有实际领料或流转历史，不能编辑或取消";
  if(!documents.isEmpty())return "请先撤销关联单据："+documents.stream().limit(3).map(d->text(d.get("number"))+"（"+switch(text(d.get("status"))){case "DRAFT"->"草稿";case "PENDING_REVIEW"->"待复验";case "RETURNED"->"已退回";default->"已过账";}+"）").collect(java.util.stream.Collectors.joining("、"));
  return "";
 }
 private void unused(long f,Map<String,Object> e){unused(f,e,false);}
 private void unused(long f,Map<String,Object> e,boolean compensated){
  long eid=number(e.get("id"));boolean history=jdbc.queryForObject("SELECT COUNT(*) FROM metal_production_execution_event WHERE factory_id=? AND execution_id=?"+(compensated?" AND reversed=0":""),Integer.class,f,eid)>0;
  var documents=jdbc.queryForList("SELECT number,status FROM metal_storage_document WHERE factory_id=? AND execution_id=? AND deleted=0 AND status NOT IN ('CANCELLED','REVERSED')"+(compensated?" AND NOT(type='REVERSAL' AND status='POSTED')":"")+" ORDER BY id",f,eid);
  String reason=unusedReason(view(e),history,documents);if(!reason.isEmpty())throw new ServiceException(reason,409);
 }
 @Transactional(rollbackFor=Exception.class)
 public Map<String,Object> edit(long eid,Map<String,Object> body){
  allow("metal:work-order:execute");long f=scope.resolveFactory(id(body.get("factoryId")));scope.lockFactories(List.of(f));String action="edit-execution:"+eid;var previous=replay(f,body,action);if(previous!=null)return previous;
  var e=execution(eid,f,true);version(e,body.get("version"));if(e.get("batch_id")==null)throw new ServiceException("加工记录未关联生产批次",409);active(order(number(e.get("order_id")),f,true));
  if(e.get("batch_id")!=null)throw new ServiceException("统一生产批次的加工计划须随批次管理，不能从旧加工记录入口改写",409);
  if(!scope.isAdmin()&&number(e.get("processor_id"))!=SecurityUtils.getUserId())throw new ServiceException("只能编辑本人未开始的加工批次",403);
  unused(f,e);if(closed(one("SELECT execution_closed FROM metal_production_order_step WHERE id=?",e.get("order_step_id")).get("execution_closed")))throw new ServiceException("工序已完成，不能编辑批次",409);
  Long person=id(body.get("processorId")),planned=id(body.get("plannedQuantity"));if(person==null)throw new ServiceException("请选择加工人员",400);processor(person,f);
  if("PIECE".equals(e.get("measurement_mode"))&&planned==null||planned!=null&&planned>Integer.MAX_VALUE)throw new ServiceException("本批计划件数须为1至2147483647的整数",400);
  String reason=text(body.get("reason")).trim();if(reason.isEmpty()||reason.length()>500)throw new ServiceException("修改原因必填且最多500字",400);
  jdbc.update("UPDATE metal_production_execution SET processor_id=?,planned_quantity=?,version=version+1 WHERE factory_id=? AND id=?",person,planned,f,eid);
  var result=view(execution(eid,f,false));result.put("change",Map.of("previousProcessorId",text(e.get("processor_id")),"previousPlannedQuantity",text(e.get("planned_quantity")),"reason",reason));return remember(f,body,action,result);
 }
 private Map<String,Object> replay(long f,Map<String,Object> body,String action){String key=text(body.get("requestId"));ProductionOrderService.validRequestId(key);var rows=jdbc.queryForList("SELECT action,request_hash,CAST(result AS CHAR) result FROM metal_production_execution_operation WHERE factory_id=? AND actor_id=? AND request_id=? FOR UPDATE",f,SecurityUtils.getUserId(),key.toLowerCase(Locale.ROOT));if(rows.isEmpty())return null;var r=rows.get(0);if(!action.equals(r.get("action"))||!fingerprint(body).equals(r.get("request_hash")))throw new ServiceException("相同请求标识的内容已变化",409);return JSON.parseObject(text(r.get("result")));}
 private Map<String,Object> remember(long f,Map<String,Object> body,String action,Map<String,Object> result){jdbc.update("INSERT INTO metal_production_execution_operation(factory_id,actor_id,request_id,action,request_hash,result) VALUES(?,?,?,?,?,?)",f,SecurityUtils.getUserId(),text(body.get("requestId")).toLowerCase(Locale.ROOT),action,fingerprint(body),JSON.toJSONString(result,com.alibaba.fastjson2.JSONWriter.Feature.WriteMapNullValue));return result;}
 public Map<String,Object> operation(Long requested,String requestId){StorageSupport.allow(scope,"metal:work-order:execute","metal:work-order:exception-close","metal:work-order:exception-review");long f=scope.resolveFactory(requested);ProductionOrderService.validRequestId(requestId);return JSON.parseObject(text(one("SELECT CAST(result AS CHAR) result FROM metal_production_execution_operation WHERE factory_id=? AND actor_id=? AND request_id=?",f,SecurityUtils.getUserId(),requestId.toLowerCase(Locale.ROOT)).get("result")));}
 @Transactional(rollbackFor=Exception.class)
 public Map<String,Object> create(long orderId,Map<String,Object> body){allow("metal:work-order:execute");long f=scope.resolveFactory(id(body.get("factoryId")));scope.lockFactories(List.of(f));var prior=replay(f,body,"create-execution:"+orderId);if(prior!=null)return prior;throw new ServiceException("新增生产须先建立统一生产批次，再通过START_STAGE进入工序",409);}
 /**
  * First issue can create a unified batch and its first processing record in the warehouse transaction.
  */
 public Long ensureExecutionForOutbound(long f,Map<String,Object> doc,List<Map<String,Object>> lines){
  if(!"PRODUCTION_OUT".equals(text(doc.get("type"))))return id(doc.get("executionId"));
  resolveSourceDocument(f,doc);
  String mode=text(doc.get("executionMode"));
  if(!mode.isBlank()&&!Set.of("NEW","EXISTING").contains(mode))throw new ServiceException("领料方式无效",400);
  if("EXISTING".equals(mode)&&id(doc.get("executionId"))==null)throw new ServiceException("补领料请选择加工批次",400);
  Long existing=id(doc.get("executionId"));Long orderId=id(doc.getOrDefault("orderId",doc.get("productionOrderId")));
  if(existing!=null){var e=execution(existing,f,true);if(orderId==null||number(e.get("order_id"))!=orderId||!"OPEN".equals(e.get("status")))throw new ServiceException("执行批次不属于工单或已经结算",409);bindDocumentBatch(f,e,doc);doc.put("processorId",Long.toString(number(e.get("processor_id"))));doc.put("orderItemId",Long.toString(number(e.get("order_item_id"))));doc.put("orderStepId",Long.toString(number(e.get("order_step_id"))));return existing;}
  if(id(doc.get("batchId"))!=null)throw new ServiceException("已有生产批次须通过START_STAGE取得加工记录，不能重复建批",409);
  if(!"NEW".equals(mode))throw new ServiceException("请选择已有生产批次，或选择出库自动建批",409);
  if(lines.isEmpty())throw new ServiceException("自动建批须先确认领料明细",400);
  if(orderId==null||id(doc.get("orderItemId"))==null||id(doc.get("orderStepId"))==null||id(doc.get("processorId"))==null)throw new ServiceException("自动建批须填写工单、产品组、首道工序和加工人员",400);
  String status=text(order(orderId,f,true).get("status"));
  requireUnfinishedOrder(status);
  if(!productionIssueAllowed(orderId,status))throw new ServiceException("工单生产已结清且成品已验收，请核对完工，不能新增生产领料",409);
  var result=new ProductionBatchService(jdbc,scope,this).createForOutbound(f,doc);
  long created=number(result.get("executionId"));doc.put("batchId",result.get("batchId"));doc.put("executionId",String.valueOf(created));doc.put("autoCreatedExecution",true);return created;
}
 // A batch keeps its identity; each ordered stage owns a separate processing record.
 long createForBatch(long f,long batchId,Map<String,Object> body){
  var batch=one("SELECT * FROM metal_production_batch WHERE factory_id=? AND id=? FOR UPDATE",f,batchId);
  if(!"ACTIVE".equals(batch.get("lifecycle")))throw new ServiceException("生产批次已退出流转",409);
  long orderId=number(batch.get("order_id")),itemId=number(batch.get("order_item_id"));
  active(order(orderId,f,true));
  var route=ProductionBatchService.routeSnapshot(jdbc,itemId);
  if(!StorageSupport.hash(route).equals(StorageSupport.hash(JSON.parseObject(text(batch.get("route_snapshot"))))))throw new ServiceException("工单产品或冻结路线已变化，请先核对生产批次",409);
  var steps=(List<?>)route.get("steps");Long step=id(body.get("orderStepId"));
  var records=jdbc.queryForList("SELECT e.*,s.sequence_no FROM metal_production_execution e JOIN metal_production_order_step s ON s.id=e.order_step_id WHERE e.factory_id=? AND e.batch_id=? AND e.status<>'CANCELLED' ORDER BY s.sequence_no,e.id FOR UPDATE",f,batchId);
  var inherited=batch.get("completed_step_ids")==null?List.of():JSON.parseArray(text(batch.get("completed_step_ids")));
  int base=inherited.size();
  for(int i=0;i<base;i++)if(i>=steps.size()||!text(inherited.get(i)).equals(text(((Map<?,?>)steps.get(i)).get("id"))))throw new ServiceException("继承完成阶段与冻结路线不一致",409);
  int local=nextStageIndex(steps.subList(base,steps.size()),records),next=base+local;
  if(next>=steps.size()||step==null||number(((Map<?,?>)steps.get(next)).get("id"))!=step)throw new ServiceException("只能按冻结工序节点顺序进入下一工序，不得跳过、重做或合并重复工序",409);
  if(next>0){Map<String,Object> previous;if(local>0)previous=records.get(local-1);else{previous=new LinkedHashMap<>();previous.put("order_step_id",inherited.get(base-1));previous.put("output_quantity",batch.get("planned_quantity"));}requireWholeStageReady(f,batch,previous);}
  if(body.get("plannedQuantity")!=null&&!Objects.equals(id(body.get("plannedQuantity")),id(batch.get("planned_quantity"))))throw new ServiceException("加工计划必须沿用生产批次计划",400);
  var input=new LinkedHashMap<String,Object>();input.put("orderItemId",itemId);input.put("orderStepId",step);input.put("processorId",body.get("processorId"));input.put("plannedQuantity",batch.get("planned_quantity"));
  return insertExecution(f,orderId,input,false,batchId);
 }
 long createCarryExecution(long f,long batchId,long step,long processor){
  var batch=one("SELECT * FROM metal_production_batch WHERE factory_id=? AND id=? FOR UPDATE",f,batchId);
  var body=new LinkedHashMap<String,Object>();body.put("orderItemId",batch.get("order_item_id"));body.put("orderStepId",step);body.put("processorId",processor);body.put("plannedQuantity",batch.get("planned_quantity"));
  return insertExecution(f,number(batch.get("order_id")),body,false,batchId);
 }
 static int nextStageIndex(List<?> steps,List<Map<String,Object>> records){
  if(records.size()>steps.size())throw new ServiceException("加工记录超出冻结路线，请核对历史来源",409);
  for(int i=0;i<records.size();i++){
   var record=records.get(i);
   if(!"CLOSED".equals(text(record.get("status"))))throw new ServiceException("本批仍有未结束加工记录，部分完成须先拆分批次后才能独立下移",409);
   if(number(record.get("order_step_id"))!=number(((Map<?,?>)steps.get(i)).get("id")))throw new ServiceException("已有加工记录与冻结路线顺序不符",409);
  }
  return records.size();
 }
 private void requireWholeStageReady(long f,Map<String,Object> batch,Map<String,Object> previous){
  long batchId=number(batch.get("id")),stepId=number(previous.get("order_step_id"));
  boolean transformed=batch.get("completed_step_ids")!=null;
  if(!jdbc.queryForList("SELECT id FROM metal_storage_document WHERE factory_id=? AND execution_id=? AND deleted=0 AND status IN ('DRAFT','PENDING_REVIEW','RETURNED') ORDER BY id FOR UPDATE",f,previous.get("id")).isEmpty())throw new ServiceException("上道工序仍有未处理单据，不能进入下道",409);
  var slices=jdbc.queryForList("SELECT sl.id,sl.weight,sl.quantity,st.origin_step_id,CAST(se.result AS CHAR) receipt FROM metal_storage_batch_slice sl JOIN metal_storage_stock st ON st.id=sl.stock_id AND st.factory_id=sl.factory_id JOIN metal_storage_event se ON se.factory_id=st.factory_id AND se.document_id=st.origin_document_id AND se.line_id=st.origin_line_id AND se.action='INBOUND' AND se.reversed_by IS NULL WHERE sl.factory_id=? AND sl.batch_id=? ORDER BY sl.id FOR UPDATE",f,batchId);
  BigDecimal available=BigDecimal.ZERO;long pieces=0;
  for(var slice:slices){
   BigDecimal weight=amount(slice.get("weight"));long quantity=number(slice.get("quantity"));
   if(number(slice.get("origin_step_id"))!=stepId){if(weight.signum()>0||quantity>0)throw new ServiceException("本批仍有其他阶段实物，不能整批进入下道",409);continue;}
   var receipt=JSON.parseObject(text(slice.get("receipt")));
   if(receipt==null||!transformed&&(weight.compareTo(amount(receipt.get("netWeight")))!=0||quantity!=number(receipt.get("quantity"))))throw new ServiceException("上道产出已被领用、交付或调整，须核清剩余批次后再进入下道",409);
   if(!jdbc.queryForList("SELECT r.id FROM metal_storage_reservation r JOIN metal_storage_reservation_session s ON s.session_id=r.session_id AND s.factory_id=r.factory_id WHERE r.factory_id=? AND r.stock_slice_id=? AND (s.status='BOUND' OR (s.status='TEMP' AND s.expires_at>NOW())) FOR UPDATE",f,slice.get("id")).isEmpty())throw new ServiceException("上道产出仍被其他单据预占，请先核实并释放",409);
   available=available.add(weight);pieces+=quantity;
  }
  if(available.signum()<=0)throw new ServiceException("本批没有可承接的已验收产出",409);
  var stage=one("SELECT measurement_mode FROM metal_production_order_step WHERE id=?",stepId);
  if("PIECE".equals(stage.get("measurement_mode")))requireWholeQuantity(id(batch.get("planned_quantity")),transformed?number(batch.get("planned_quantity")):number(previous.get("output_quantity")),pieces);
 }
 static void requireWholeQuantity(Long planned,long produced,long available){
  if(planned==null||produced!=planned||available!=planned)throw new ServiceException("上道工序尚未完成本批全部计划件数；部分产出须拆批后才能独立进入下道",409);
 }
 private long insertExecution(long f,long orderId,Map<String,Object> body,boolean auto){return insertExecution(f,orderId,body,auto,null);}
 private long insertExecution(long f,long orderId,Map<String,Object> body,boolean auto,Long batchId){
  var order=order(orderId,f,true);active(order);Long item=id(body.get("orderItemId")),step=id(body.get("orderStepId")),person=id(body.get("processorId"));if(item==null||step==null||person==null)throw new ServiceException("请选择产品组、工序和加工人员",400);processor(person,f);var s=one("SELECT s.*,i.product_id,i.quantity FROM metal_production_order_step s JOIN metal_production_order_item i ON i.id=s.item_id WHERE s.id=? AND i.id=? AND i.order_id=? FOR UPDATE",step,item,orderId);if(closed(s.get("execution_closed")))throw new ServiceException("工序已关闭",409);Long planned=id(body.get("plannedQuantity"));if(batchId==null&&"PIECE".equals(s.get("measurement_mode"))&&planned==null)throw new ServiceException("按件工序必须填写本批计划数量",400);if(planned!=null&&planned>Integer.MAX_VALUE)throw new ServiceException("本批计划数量超出整数范围",400);
  if(batchId==null&&!jdbc.queryForList("SELECT id FROM metal_production_batch WHERE factory_id=? AND order_item_id=? AND lifecycle<>'CANCELLED' FOR UPDATE",f,item).isEmpty())throw new ServiceException("产品组已建立统一生产批次，请从生产批次入口建立加工记录",409);
  var stockIds=new LinkedHashSet<Long>();Object sources=body.get("inheritedStockIds");if(sources instanceof List<?> list){if(list.size()>100)throw new ServiceException("承接来源过多",400);for(Object source:list)stockIds.add(Objects.requireNonNull(id(source)));}
  if(auto)for(var line:bodyLines(body)){Long stockId=id(line.getOrDefault("stockId",line.get("inventoryId")));if(stockId!=null)stockIds.add(stockId);}
  List<Map<String,Object>> inherited=new ArrayList<>();for(long stock:stockIds){var inventory=one("SELECT * FROM metal_storage_stock WHERE id=? AND factory_id=? FOR UPDATE",stock,f);if(!"SEMI".equals(inventory.get("category")))continue;if(number(inventory.get("product_id"))!=number(s.get("product_id")))throw new ServiceException("承接来源须为同厂同产品合格半成品",400);var identity=JSON.parseObject(text(inventory.get("identity_snapshot")));requireSemiIdentity(identity,productSnapshot(item));requirePrefix(item,number(s.get("sequence_no")),identity);if(number(inventory.get("origin_order_id"))==orderId&&number(identity.get("originItemId"))==item)continue;inherited.add(Map.of("stockId",Long.toString(stock),"completedProcessIds",identity.getOrDefault("completedProcessIds",List.of()),"sourceOrderId",Objects.toString(inventory.get("origin_order_id"),"")));if(inherited.size()>100)throw new ServiceException("承接来源过多",400);}
  return insert("INSERT INTO metal_production_execution(factory_id,order_id,order_item_id,order_step_id,processor_id,planned_quantity,inherited_snapshot,create_by,auto_created,batch_id) VALUES(?,?,?,?,?,?,?,?,?,?)",f,orderId,item,step,person,planned,JSON.toJSONString(inherited),SecurityUtils.getUserId(),auto,batchId);
 }
 @SuppressWarnings("unchecked")
 private static List<Map<String,Object>> bodyLines(Map<String,Object> body){Object raw=body.get("lines");if(!(raw instanceof List<?> list))return List.of();var out=new ArrayList<Map<String,Object>>();for(Object row:list)if(row instanceof Map<?,?> map)out.add((Map<String,Object>)map);return out;}
 /** Cancel an auto-created OPEN batch that never posted events and has no remaining live documents. */
 public boolean cancelUnusedAutoExecution(long f,Long executionId,Long excludingDocument){
  if(executionId==null)return false;var rows=jdbc.queryForList("SELECT e.*,e.auto_created autoCreated FROM metal_production_execution e WHERE e.id=? AND e.factory_id=? FOR UPDATE",executionId,f);if(rows.isEmpty())return false;var e=rows.get(0);if(id(e.get("batch_id"))==null)return false;if(!Boolean.TRUE.equals(e.get("autoCreated"))&&!"1".equals(Objects.toString(e.get("autoCreated"),"")))return false;if(!"OPEN".equals(text(e.get("status"))))return false;if(jdbc.queryForObject("SELECT COUNT(*) FROM metal_production_execution_event WHERE factory_id=? AND execution_id=?",Integer.class,f,executionId)>0)return false;var args=new ArrayList<Object>(List.of(f,executionId));String exclude="";if(excludingDocument!=null){exclude=" AND id<>?";args.add(excludingDocument);}if(jdbc.queryForObject("SELECT COUNT(*) FROM metal_storage_document WHERE factory_id=? AND execution_id=? AND deleted=0 AND status NOT IN ('CANCELLED','REVERSED')"+exclude,Integer.class,args.toArray())>0)return false;if(jdbc.queryForObject("SELECT COUNT(*) FROM metal_storage_reservation_session WHERE factory_id=? AND auto_execution_id=? AND (status='BOUND' OR (status='TEMP' AND expires_at>NOW()))",Integer.class,f,executionId)>0)return false;jdbc.update("UPDATE metal_production_execution SET status='CANCELLED',close_reason=?,closed_at=NOW(),version=version+1 WHERE id=? AND factory_id=? AND status='OPEN'","出库自动建批后单据撤销，空批次已取消",executionId,f);jdbc.update("UPDATE metal_production_batch b SET lifecycle='CANCELLED',version=version+1 WHERE b.factory_id=? AND b.id=? AND lifecycle='ACTIVE' AND NOT EXISTS(SELECT 1 FROM metal_production_execution x WHERE x.factory_id=b.factory_id AND x.batch_id=b.id AND x.status<>'CANCELLED') AND NOT EXISTS(SELECT 1 FROM metal_storage_batch_slice s WHERE s.factory_id=b.factory_id AND s.batch_id=b.id AND (s.weight>0 OR s.quantity>0))",f,e.get("batch_id"));return true;
 }
 private List<Long> previousProcesses(long item,long sequence){return jdbc.queryForList("SELECT process_id FROM metal_production_order_step WHERE item_id=? AND sequence_no<? ORDER BY sequence_no",Long.class,item,sequence);}
 static boolean matchesStage(List<String> required,List<String> done){return required.equals(done);}
 public List<Map<String,Object>> inheritanceOptions(long orderId,long stepId,Long requested){allow("metal:work-order:execute");long f=scope.resolveFactory(requested);order(orderId,f,false);var step=one("SELECT s.*,i.product_id FROM metal_production_order_step s JOIN metal_production_order_item i ON i.id=s.item_id WHERE s.id=? AND i.order_id=?",stepId,orderId);var required=previousProcesses(number(step.get("item_id")),number(step.get("sequence_no"))).stream().map(String::valueOf).toList();List<Map<String,Object>> result=new ArrayList<>();for(var row:jdbc.queryForList("SELECT st.*,w.name warehouse_name FROM metal_storage_stock st JOIN metal_warehouse w ON w.warehouse_id=st.warehouse_id WHERE st.factory_id=? AND st.category='SEMI' AND st.product_id=? AND st.net_weight>0 ORDER BY st.id",f,step.get("product_id"))){var identity=JSON.parseObject(text(row.get("identity_snapshot")));Object raw=identity.get("completedProcessIds");var done=raw instanceof List<?> list?list.stream().map(Object::toString).toList():List.<String>of();if(matchesStage(required,done)&&matchesSemiIdentity(identity,productSnapshot(number(step.get("item_id"))))){var item=view(row);item.put("identity",identity);result.add(item);}}return result;}
 private Map<String,Object> productSnapshot(long item){return JSON.parseObject(text(one("SELECT CAST(product_snapshot AS CHAR) snapshot FROM metal_production_order_item WHERE id=?",item).get("snapshot")));}
 static boolean matchesSemiIdentity(Map<String,Object> source,Map<String,Object> target){
  for(String field:List.of("metalTypeId","specification"))if(!text(source.get(field)).trim().equals(text(target.get(field)).trim()))return false;
  String actual=text(source.get("purity")).trim(),required=text(target.get("purity")).trim();
  if(required.isEmpty())return true;
  if(actual.isEmpty())return false;
  return actual.matches("[0-9]+(?:[.][0-9]+)?") && required.matches("[0-9]+(?:[.][0-9]+)?")
      && new BigDecimal(actual).compareTo(new BigDecimal(required)) == 0;
 }
 private static void requireSemiIdentity(Map<String,Object> source,Map<String,Object> target){if(!matchesSemiIdentity(source,target))throw new ServiceException("半成品的金属种类、规格或纯度与工单产品快照不匹配",409);}
 private void requirePrefix(long item,long sequence,Map<String,Object> identity){Object raw=identity.get("completedProcessIds");List<String> done=raw instanceof List<?> list?list.stream().map(Object::toString).toList():List.of();var required=previousProcesses(item,sequence).stream().map(String::valueOf).toList();if(!matchesStage(required,done))throw new ServiceException("来源加工阶段顺序不能承接目标工序；不得跳过或合并重复工序",409);}
 private List<Long> completedProcesses(Map<String,Object> e){var result=new ArrayList<>(previousProcesses(number(e.get("order_item_id")),number(e.get("sequence_no"))));result.add(number(e.get("process_id")));return result;}
 static Long documentId(Object value,String field){
  if(text(value).isBlank())return null;
  String message = field + "须为正整数";
  long result = integer(value, message);
  if (result <= 0) {
   throw new ServiceException(message, 400);
  }
  return result;
 }
 public void prepareDocument(long factory,Map<String,Object> doc){
  if(!Set.of("PRODUCTION_OUT","PROCESS_RAW_IN","SEMI_IN","PRODUCT_IN","RAW_RETURN","RECOVERY_RETURN").contains(text(doc.get("type"))))return;
  resolveSourceDocument(factory,doc);
  var execution=linkedExecution(factory,doc);active(order(number(execution.get("order_id")),factory,true));
 }
 private static final String POSTED_OUTBOUND = """
     SELECT d.id, d.number, d.order_id documentOrderId, e.id executionId, e.order_id orderId,
            i.id orderItemId, s.id orderStepId, e.processor_id processorId, e.batch_id batchId,
            e.status executionStatus, o.status orderStatus, o.flow_version flowVersion, b.lifecycle
       FROM metal_storage_document d
       LEFT JOIN metal_production_execution e ON e.id=d.execution_id AND e.factory_id=d.factory_id
       LEFT JOIN metal_production_order_step s ON s.id=e.order_step_id
       LEFT JOIN metal_production_order_item i ON i.id=e.order_item_id
       LEFT JOIN metal_production_order o ON o.id=e.order_id AND o.factory_id=d.factory_id AND o.deleted=0
       LEFT JOIN metal_production_batch b ON b.id=e.batch_id AND b.factory_id=d.factory_id
      WHERE d.factory_id=? AND d.type='PRODUCTION_OUT' AND d.status='POSTED' AND d.deleted=0
     """;
 private static final List<String> SOURCE_FIELDS = List.of("orderId", "orderItemId", "orderStepId", "processorId", "executionId", "batchId");

 private static String sourceProblem(Map<String, Object> source) {
  if (source.get("executionId") == null || source.get("orderStatus") == null
      || source.get("orderStepId") == null || source.get("orderItemId") == null || source.get("processorId") == null) {
   return "原出库单的生产关联不存在或不属于当前工厂";
  }
  if (source.get("batchId") == null) {
   return "原出库单未关联生产批次";
  }
  if (source.get("documentOrderId") != null && !text(source.get("documentOrderId")).equals(text(source.get("orderId")))) {
   return "原出库单与工单、工序、人员或加工关系不一致，请重新加载";
  }
  if (number(source.get("flowVersion")) == 0) {
   return "工单未配置生产流转";
  }
  if (Set.of("COMPLETED", "EXCEPTION_COMPLETED").contains(source.get("orderStatus"))) {
   return "工单已完工，请重新选择";
  }
  if (!"ACTIVE".equals(source.get("lifecycle"))) {
   return "生产批次已完成或退出流转，不能继续生产单据";
  }
  return "OPEN".equals(source.get("executionStatus")) ? null : "原出库单对应加工已结束";
 }

 public void resolveSourceDocument(long factory, Map<String, Object> doc) {
  Long sourceId = documentId(doc.get("sourceOutboundId"), "原出库单编号");
  if (sourceId == null) {
   return;
  }
  if (!text(doc.get("type")).isBlank() && !Set.of("PRODUCTION_OUT", "PROCESS_RAW_IN", "SEMI_IN", "PRODUCT_IN",
      "RAW_RETURN", "RECOVERY_RETURN").contains(text(doc.get("type")))) {
   throw new ServiceException("本单据类型不接受生产原出库单关联", 400);
  }
  var source = one(POSTED_OUTBOUND + " AND d.id=? FOR UPDATE", factory, sourceId);
  String problem = sourceProblem(source);
  if (problem != null) {
   throw new ServiceException(problem, 409);
  }
  for (String field : SOURCE_FIELDS) {
   Long supplied = documentId(doc.get(field), field);
   if (supplied != null && !supplied.equals(id(source.get(field)))) {
    throw new ServiceException("原出库单与工单、工序、人员或加工关系不一致，请重新加载", 409);
   }
   doc.put(field, text(source.get(field)));
  }
 }

 public List<Map<String,Object>> sourceOutboundOptions(long factory) {
  List<Map<String,Object>> result = new ArrayList<>();
  for (var source : jdbc.queryForList(POSTED_OUTBOUND + " ORDER BY d.id DESC", factory)) {
   var option = new LinkedHashMap<String,Object>();
   option.put("id", text(source.get("id")));
   option.put("sourceOutboundId", text(source.get("id")));
   option.put("number", source.get("number"));
   option.put("orderId", text(source.get("documentOrderId")));
   String problem = sourceProblem(source);
   option.put("available", problem == null);
   if (problem == null) {
    SOURCE_FIELDS.forEach(field -> option.put(field, text(source.get(field))));
   } else {
    option.put("unavailableReason", problem);
   }
   result.add(option);
  }
  return result;
 }
 private void bindDocumentBatch(long factory,Map<String,Object> execution,Map<String,Object> doc){
  Long actual=id(execution.get("batch_id")),supplied=documentId(doc.get("batchId"),"生产批次编号");
  if(actual==null)throw new ServiceException("加工记录未关联生产批次",409);
  if(supplied!=null&&!actual.equals(supplied))throw new ServiceException("生产批次与工序加工记录不一致",409);
  var batch=one("SELECT lifecycle FROM metal_production_batch WHERE factory_id=? AND id=? FOR UPDATE",factory,actual);
  if(!"ACTIVE".equals(batch.get("lifecycle")))throw new ServiceException("生产批次已完成或退出流转，不能继续生产单据",409);
  doc.put("batchId",actual.toString());
 }
 private boolean hasOpenExecutions(String where,Object...args){return !jdbc.queryForList("SELECT id FROM metal_production_execution WHERE "+where+" AND status='OPEN' LIMIT 1",args).isEmpty();}
 private Map<String,Object> linkedExecution(long factory,Map<String,Object> doc){
  Long orderId=documentId(text(doc.get("orderId")).isBlank()?doc.get("productionOrderId"):doc.get("orderId"),"生产工单编号"),executionId=documentId(doc.get("executionId"),"加工批次编号");
  if(executionId==null)throw new ServiceException("请选择加工批次",400);
  var execution=execution(executionId,factory,true);
  bindDocumentBatch(factory,execution,doc);
  if(orderId!=null&&number(execution.get("order_id"))!=orderId)throw new ServiceException("加工批次与生产工单不一致，请重新选择",409);
  if(!"OPEN".equals(execution.get("status")))throw new ServiceException("加工批次已取消或已结清，不能继续办理单据",409);
  for(var field:List.of(new String[]{"orderItemId","order_item_id","产品组编号"},new String[]{"orderStepId","order_step_id","工序编号"},new String[]{"processorId","processor_id","加工人员编号"})){
   Long supplied=documentId(doc.get(field[0]),field[2]);long actual=number(execution.get(field[1]));
   if(supplied!=null&&supplied!=actual)throw new ServiceException(field[2]+"与加工批次不一致，请重新选择批次",409);
   doc.put(field[0],Long.toString(actual));
  }
  orderId=number(execution.get("order_id"));doc.put("orderId",orderId.toString());doc.put("productionOrderId",orderId.toString());
  if(Set.of("PROCESS_RAW_IN","SEMI_IN","PRODUCT_IN").contains(text(doc.get("type")))){
   String expected=switch(text(execution.get("output_category"))){case "RAW"->"PROCESS_RAW_IN";case "SEMI"->"SEMI_IN";case "PRODUCT"->"PRODUCT_IN";default->throw new ServiceException("加工批次的冻结产出类别未配置，请核对工单工序",409);};
   if(!receiptTypeAllowed(text(execution.get("output_category")),text(doc.get("type")))){String label=switch(expected){case "PROCESS_RAW_IN"->"加工原材料入库";case "SEMI_IN"->"半成品入库";default->"成品入库";};throw new ServiceException("当前加工批次仅支持“"+label+"”，请编辑草稿更正单据类型并重新核对物料明细",409);}
  }
  return execution;
 }
 static boolean receiptTypeAllowed(String category,String type){return switch(category){case "RAW"->type.equals("PROCESS_RAW_IN");case "SEMI"->Set.of("SEMI_IN","PROCESS_RAW_IN").contains(type);case "PRODUCT"->type.equals("PRODUCT_IN");default->false;};}
 private void validateBatchSource(long f,Map<String,Object> execution,Map<String,Object> line,Map<String,Object> stock,Map<String,Object> identity){
  Long batch=id(execution.get("batch_id"));Long sliceId=documentId(line.get("stockSliceId"),"库存份额编号");
  if(batch==null){
   if(sliceId!=null&&one("SELECT batch_id FROM metal_storage_batch_slice WHERE factory_id=? AND stock_id=? AND id=? FOR UPDATE",f,stock.get("id"),sliceId).get("batch_id")!=null)throw new ServiceException("历史未映射加工记录不能领用统一生产批次的库存份额",409);
   return;
  }
  if(sliceId==null)throw new ServiceException("统一生产批次领料必须选择实际库存份额",400);
  var slice=one("SELECT batch_id FROM metal_storage_batch_slice WHERE factory_id=? AND stock_id=? AND id=? FOR UPDATE",f,stock.get("id"),sliceId);
  Long source=id(slice.get("batch_id"));long sequence=number(execution.get("sequence_no"));
  if(sequence==1){
   if(source!=null||!"RAW".equals(stock.get("category"))||stock.get("origin_step_id")!=null||number(identity.get("sourceExecutionId"))>0)throw new ServiceException("首道领料只能使用未绑定生产身份的普通原料，历史生产产出须先核实映射",409);
  }else{
   var target=one("SELECT planned_quantity FROM metal_production_batch WHERE factory_id=? AND id=?",f,batch);
   if(!batch.equals(source)&&target.get("planned_quantity")!=null)throw new ServiceException("后道工序只能领取本生产批次上道的实际产出份额",409);
   if(source==null||number(stock.get("origin_order_id"))!=number(execution.get("order_id"))||number(identity.get("originItemId"))!=number(execution.get("order_item_id")))throw new ServiceException("后道领料须使用同工单、同产品组上道已复验产出",409);
   var required=jdbc.queryForList("SELECT id FROM metal_production_order_step WHERE item_id=? AND sequence_no<? ORDER BY sequence_no",Long.class,execution.get("order_item_id"),sequence);
   Object raw=identity.get("completedStepIds");var done=raw instanceof List<?> list?list.stream().map(String::valueOf).toList():List.<String>of();
   if(required.isEmpty()||number(stock.get("origin_step_id"))!=required.get(required.size()-1)||!matchesStage(required.stream().map(String::valueOf).toList(),done))throw new ServiceException("来源工单工序节点与本批前道阶段不符，不得跳过重复工序",409);
  }
  Long supplied=documentId(line.get("sourceBatchId"),"来源生产批次编号");if(supplied!=null&&!supplied.equals(source))throw new ServiceException("库存份额来源批次已变化，请刷新核对",409);
  line.put("sourceBatchId",source==null?null:source.toString());
 }
 /** Called before posting by the new document service; it already owns factory/stock locks. */
 public void validateDocument(Long f,Map<String,Object> doc,List<Map<String,Object>> lines){String type=text(doc.get("type"));if(!Set.of("PRODUCTION_OUT","PROCESS_RAW_IN","SEMI_IN","PRODUCT_IN","RAW_RETURN","RECOVERY_RETURN").contains(type))return;var e=linkedExecution(f,doc);long orderId=number(e.get("order_id")),eid=number(e.get("id"));var order=order(orderId,f,true);active(order);
  BigDecimal total=BigDecimal.ZERO;long quantity=0;List<BigDecimal> outputPool=e.get("batch_id")!=null&&Set.of("PROCESS_RAW_IN","SEMI_IN","PRODUCT_IN","RECOVERY_RETURN").contains(type)?new ArrayList<>(new ProductionSourceBalances(jdbc).remaining(eid)):null;
  for(var line:lines){BigDecimal weight=documentWeight(type,line);if(!validDocumentWeight(type,line))throw new ServiceException("生产发出净重必须为正数，实收不得为负",400);total=total.add(weight);quantity+=productionQuantity(type,e,line);
   if(type.equals("RAW_RETURN")&&line.get("carryAllocationId")!=null){new ProductionBatchMaterialService(jdbc).requireCarryReturn(f,eid,line);}
   else if(type.equals("RAW_RETURN")){Long sourceLine=id(line.get("issueLineId")),sourceStock=id(line.getOrDefault("stockId",line.get("inventoryId")));if(sourceLine==null||sourceStock==null||jdbc.queryForObject("SELECT COUNT(*) FROM metal_storage_issue_allocation a JOIN metal_storage_document d ON d.id=a.document_id WHERE a.line_id=? AND a.stock_id=? AND a.factory_id=? AND d.execution_id=? AND d.status='POSTED' AND d.type='PRODUCTION_OUT'",Integer.class,sourceLine,sourceStock,f,eid)==0)throw new ServiceException("原样退料必须引用本批实际领料明细和相同来源库存",409);}
   if(type.equals("RECOVERY_RETURN")){
    line.put("ownerId",order.get("customer_id"));
    if(outputPool!=null){
     var parts=ProductionSourceBalances.take(outputPool,weight);var material=one("SELECT material_form FROM metal_material WHERE material_id=? AND factory_id=? AND del_flag='0'",id(line.get("materialId")),f);
     var recovery=new LinkedHashMap<String,Object>();recovery.put("originOrderId",Long.toString(orderId));recovery.put("originItemId",Long.toString(number(e.get("order_item_id"))));recovery.put("originStepId",Long.toString(number(e.get("order_step_id"))));recovery.put("sourceExecutionId",Long.toString(eid));recovery.put("form",material.get("material_form"));recovery.put("originCustomerWeight",parts.get(0).toPlainString());recovery.put("originFactoryWeight",parts.get(1).toPlainString());recovery.put("originOutputWeight",weight.toPlainString());line.put("productionIdentity",recovery);
    }
   }
   if(type.equals("PRODUCTION_OUT")){Long stockId=id(line.getOrDefault("stockId",line.get("inventoryId")));if(stockId==null)throw new ServiceException("请选择实际来源库存",400);var stock=one("SELECT * FROM metal_storage_stock WHERE id=? AND factory_id=? FOR UPDATE",stockId,f);new ProductionSourceBalances(jdbc).requireAcyclicInput(f,eid,stockId);String semantic=text(e.get("semantic_code")),category=text(stock.get("category"));var identity=JSON.parseObject(text(stock.get("identity_snapshot")));validateBatchSource(f,e,line,stock,identity);var product=JSON.parseObject(text(one("SELECT CAST(product_snapshot AS CHAR) snapshot FROM metal_production_order_item WHERE id=?",e.get("order_item_id")).get("snapshot")));if(!text(identity.get("metalTypeId")).equals(text(product.get("metalTypeId"))))throw new ServiceException("领料金属种类与本批产品快照不符",409);if(semantic.equals("ACID_WASH")&&(!category.equals("RAW")||!Set.of("POWDER","UNTREATED").contains(text(identity.get("form")))))throw new ServiceException("酸洗只能投入本厂未处理原料或粉料",409);if(semantic.equals("SMELTING")&&!category.equals("RAW"))throw new ServiceException("熔锭投入必须是原材料",409);if(category.equals("PRODUCT"))throw new ServiceException("不能将成品作为普通生产领料",409);if(category.equals("SEMI")){if(number(stock.get("product_id"))!=number(e.get("product_id")))throw new ServiceException("半成品产品与本批产品不符",409);requireSemiIdentity(identity,product);requirePrefix(number(e.get("order_item_id")),number(e.get("sequence_no")),identity);if(number(stock.get("origin_order_id"))!=orderId||number(identity.get("originItemId"))!=number(e.get("order_item_id"))){var inherited=JSON.parseArray(text(e.get("inherited_snapshot")),Map.class);if(inherited.stream().noneMatch(x->text(x.get("stockId")).equals(stockId.toString())))throw new ServiceException("其他工单或产品组半成品须先在执行批次明确承接其已完成阶段",409);}}else if(number(e.get("sequence_no"))>1){var previous=one("SELECT output_category,output_form,output_material_id FROM metal_production_order_step WHERE item_id=? AND sequence_no=?",e.get("order_item_id"),number(e.get("sequence_no"))-1);if("SEMI".equals(previous.get("output_category")))throw new ServiceException("上道工序产出半成品，当前只能领取对应阶段的半成品",409);if(previous.get("output_material_id")!=null&&number(stock.get("material_id"))!=number(previous.get("output_material_id")))throw new ServiceException("原材料规格/目录须匹配上道工序冻结的产出物料",409);if("METAL".equals(previous.get("output_form"))&&!"METAL".equals(identity.get("form")))throw new ServiceException("当前工序要求已经酸洗形成的金属料",409);}line.put("sourceExecutionId",stock.get("origin_document_id")==null?null:jdbc.queryForObject("SELECT execution_id FROM metal_storage_document WHERE id=? AND factory_id=?",Long.class,stock.get("origin_document_id"),f));}
   else if(Set.of("PROCESS_RAW_IN","SEMI_IN","PRODUCT_IN").contains(type)){if(!receiptTypeAllowed(text(e.get("output_category")),type))throw new ServiceException("入库类型与冻结的工序产出阶段不符",409);Object outputForm=e.get("output_form");if(type.equals("PROCESS_RAW_IN")&&text(e.get("output_category")).equals("SEMI")){var material=one("SELECT m.*,JSON_UNQUOTE(JSON_EXTRACT(i.product_snapshot,'$.metalTypeId')) product_metal_type FROM metal_material m JOIN metal_production_order_item i ON i.id=? WHERE m.material_id=? AND m.factory_id=? AND m.del_flag='0'",e.get("order_item_id"),id(line.get("materialId")),f);if(number(material.get("metal_type_id"))!=number(material.get("product_metal_type"))||!text(material.get("measurement_mode")).equals(text(e.get("measurement_mode"))))throw new ServiceException("加工原材料须与本批产品的金属种类和计量方式一致",409);outputForm=material.get("material_form");}else line.put("materialId",e.get("output_material_id"));line.put("category",type.equals("PROCESS_RAW_IN")?"RAW":e.get("output_category"));line.put("productId",Long.toString(number(e.get("product_id"))));line.put("measurementMode",e.get("measurement_mode"));line.put("ownerId",order.get("customer_id"));var identity=new LinkedHashMap<String,Object>();identity.put("completedProcessIds",completedProcesses(e).stream().map(String::valueOf).toList());identity.put("originOrderId",Long.toString(orderId));identity.put("originItemId",Long.toString(number(e.get("order_item_id"))));identity.put("originStepId",Long.toString(number(e.get("order_step_id"))));identity.put("sourceExecutionId",Long.toString(eid));if(e.get("batch_id")!=null){identity.put("batchId",Long.toString(number(e.get("batch_id"))));identity.put("completedStepIds",jdbc.queryForList("SELECT id FROM metal_production_order_step WHERE item_id=? AND sequence_no<=? ORDER BY sequence_no",Long.class,e.get("order_item_id"),e.get("sequence_no")).stream().map(String::valueOf).toList());}identity.put("form",outputForm);var composition=outputPool==null?netSources(eid):outputPool;var outputSplit=outputPool==null?proportion(weight,composition.get(0),composition.get(1)):ProductionSourceBalances.take(outputPool,weight);identity.put("originCustomerWeight",outputSplit.get(0).toPlainString());identity.put("originFactoryWeight",outputSplit.get(1).toPlainString());identity.put("originOutputWeight",weight.toPlainString());line.put("productionIdentity",identity);line.put("originStepId",e.get("order_step_id"));}
  }
  if(!type.equals("PRODUCTION_OUT")){BigDecimal remaining=amount(e.get("input_weight")).add(amount(e.get("carry_in_weight"))).subtract(amount(e.get("carry_out_weight"))).subtract(amount(e.get("output_weight"))).subtract(amount(e.get("returned_weight"))).subtract(amount(e.get("recovered_weight")));if(total.compareTo(remaining)>0)throw new ServiceException("产出、原样退料及回收合计不能超过本批实际领用净重",409);}
 }
 /** Called exactly once after warehouse posting, inside that same transaction. */
 public void postDocument(Long f,Map<String,Object> doc,List<Map<String,Object>> lines){String type=text(doc.get("type"));String event=switch(type){case "PRODUCTION_OUT"->"INPUT";case "PROCESS_RAW_IN","SEMI_IN","PRODUCT_IN"->"OUTPUT";case "RAW_RETURN"->"RETURN";case "RECOVERY_RETURN"->"RECOVERY";default->null;};if(event==null)return;long eid=Objects.requireNonNull(id(doc.get("executionId")));var e=execution(eid,f,true);if(e.get("batch_id")==null)throw new ServiceException("Unbatched execution is unsupported",409);long document=Objects.requireNonNull(id(doc.get("id")));List<BigDecimal> recoveryPool=e.get("batch_id")!=null&&event.equals("RECOVERY")?new ArrayList<>(new ProductionSourceBalances(jdbc).remaining(eid)):null;BigDecimal weight=BigDecimal.ZERO;long quantity=0;for(var line:lines){long lineId=Objects.requireNonNull(id(line.getOrDefault("id",line.get("lineId"))));if(jdbc.queryForObject("SELECT COUNT(*) FROM metal_production_execution_event WHERE document_id=? AND line_id=? AND event_type=?",Integer.class,document,lineId,event)>0)continue;BigDecimal w=documentWeight(type,line);long q=productionQuantity(type,e,line);BigDecimal customer=BigDecimal.ZERO,factory=BigDecimal.ZERO;if(event.equals("INPUT")){var parts=jdbc.queryForMap("SELECT COALESCE(SUM(CASE WHEN source_owner_id=customer_id THEN received_weight ELSE 0 END),0) customer_weight,COALESCE(SUM(CASE WHEN source_owner_id<>customer_id THEN received_weight ELSE 0 END),0) factory_weight FROM metal_storage_issue_allocation WHERE document_id=? AND line_id=?",document,lineId);customer=amount(parts.get("customer_weight"));factory=amount(parts.get("factory_weight"));if(customer.add(factory).compareTo(w)!=0)throw new ServiceException("领料来源分配与实收重量不一致",409);Long stockId=id(line.getOrDefault("stockId",line.get("inventoryId")));var source=one("SELECT origin_order_id,CAST(identity_snapshot AS CHAR) identity_snapshot FROM metal_storage_stock WHERE id=? AND factory_id=?",stockId,f);if(number(source.get("origin_order_id"))==number(e.get("order_id"))){var identity=JSON.parseObject(text(source.get("identity_snapshot")));if(identity.containsKey("originOutputWeight")){var split=proportion(w,amount(identity.get("originCustomerWeight")),amount(identity.get("originFactoryWeight")));customer=split.get(0);factory=split.get(1);}}}else if(event.equals("OUTPUT")){var identity=(Map<?,?>)line.get("productionIdentity");if(identity!=null){customer=amount(identity.get("originCustomerWeight"));factory=amount(identity.get("originFactoryWeight"));}}else if(recoveryPool!=null){var recovered=ProductionSourceBalances.take(recoveryPool,w);customer=recovered.get(0);factory=recovered.get(1);}if(e.get("batch_id")!=null&&event.equals("INPUT")&&line.get("posted") instanceof Map<?,?> actual&&actual.containsKey("sourceCustomerWeight")){customer=amount(actual.get("sourceCustomerWeight"));factory=amount(actual.get("sourceFactoryWeight"));if(customer.signum()<0||factory.signum()<0||customer.add(factory).compareTo(w)!=0)throw new ServiceException("实际领料来源快照与实收净重不一致",409);}long productionEvent=insert("INSERT INTO metal_production_execution_event(factory_id,execution_id,document_id,line_id,event_type,stock_id,source_execution_id,weight,quantity,customer_weight,factory_weight) VALUES(?,?,?,?,?,?,?,?,?,?,?)",f,eid,document,lineId,event,id(line.getOrDefault("stockId",line.get("inventoryId"))),id(line.get("sourceExecutionId")),w,q,customer,factory);if(e.get("batch_id")!=null)new ProductionBatchMaterialService(jdbc).recordProductionEvent(f,eid,productionEvent);weight=weight.add(w);quantity+=q;}
  String field=switch(event){case "INPUT"->"input_weight";case "OUTPUT"->"output_weight";case "RETURN"->"returned_weight";default->"recovered_weight";};String qty=event.equals("INPUT")?",input_quantity=input_quantity+?":event.equals("OUTPUT")?",output_quantity=output_quantity+?":"";if(qty.isEmpty())jdbc.update("UPDATE metal_production_execution SET "+field+"="+field+"+?,version=version+1 WHERE id=?",weight,eid);else jdbc.update("UPDATE metal_production_execution SET "+field+"="+field+"+?"+qty+",version=version+1 WHERE id=?",weight,quantity,eid);if(event.equals("INPUT")&&lines.stream().anyMatch(line->amount(line.getOrDefault("sentWeight",line.get("netWeight"))).signum()>0))jdbc.update("UPDATE metal_production_order SET first_issue_confirmed_at=COALESCE(first_issue_confirmed_at,NOW()),status='IN_PROGRESS',version=version+1,update_time=NOW() WHERE id=? AND factory_id=?",e.get("order_id"),f);
  touchBatch(f,e);

 }
 @Transactional(rollbackFor=Exception.class)
 public Map<String,Object> cancel(long eid,Map<String,Object> body){allow("metal:work-order:execute");long f=scope.resolveFactory(id(body.get("factoryId")));scope.lockFactories(List.of(f));String action="cancel-execution:"+eid;var previous=replay(f,body,action);if(previous!=null)return previous;var e=execution(eid,f,true);version(e,body.get("version"));bindDocumentBatch(f,e,new LinkedHashMap<>(body));active(order(number(e.get("order_id")),f,true));if(!scope.isAdmin()&&number(e.get("processor_id"))!=SecurityUtils.getUserId())throw new ServiceException("只能取消本人空批次",403);if(!"OPEN".equals(e.get("status")))throw new ServiceException("仅未执行的开放批次可取消",409);String reason=text(body.get("reason")).trim();if(reason.isEmpty()||reason.length()>500)throw new ServiceException("取消原因必填且最多500字",400);unused(f,e,true);jdbc.update("UPDATE metal_production_execution SET status='CANCELLED',close_reason=?,closed_at=NOW(),version=version+1 WHERE id=?",reason,eid);touchBatch(f,e);return remember(f,body,action,processingResult(eid,f,e));}
 @Transactional(rollbackFor=Exception.class)
 public Map<String,Object> close(long eid,Map<String,Object> body){allow("metal:work-order:execute");long f=scope.resolveFactory(id(body.get("factoryId")));scope.lockFactories(List.of(f));var prior=replay(f,body,"close-execution:"+eid);if(prior!=null)return prior;var e=execution(eid,f,true);version(e,body.get("version"));bindDocumentBatch(f,e,new LinkedHashMap<>(body));if(!scope.isAdmin()&&number(e.get("processor_id"))!=SecurityUtils.getUserId())throw new ServiceException("只能结束本人加工批次",403);settleExecution(f,eid,e,body);return remember(f,body,"close-execution:"+eid,processingResult(eid,f,e));}
 private void settleExecution(long f,long eid,Map<String,Object> e,Map<String,Object> body){if(!"OPEN".equals(e.get("status")))throw new ServiceException("批次已经结束",409);if(!Boolean.TRUE.equals(body.get("physicalChecked")))throw new ServiceException("请确认本批剩余实物已全部产出、原样退回或回收归库",400);if(jdbc.queryForObject("SELECT COUNT(*) FROM metal_storage_document WHERE execution_id=? AND deleted=0 AND status IN ('DRAFT','PENDING_REVIEW','RETURNED')",Integer.class,eid)>0)throw new ServiceException("本批仍有未处理仓储单据",409);BigDecimal loss=amount(e.get("input_weight")).add(amount(e.get("carry_in_weight"))).subtract(amount(e.get("carry_out_weight"))).subtract(amount(e.get("output_weight"))).subtract(amount(e.get("returned_weight"))).subtract(amount(e.get("recovered_weight")));if(jdbc.queryForObject("SELECT COUNT(*) FROM metal_production_execution_event WHERE execution_id=? AND event_type='INPUT' AND reversed=0",Integer.class,eid)==0&&amount(e.get("carry_in_weight")).signum()<=0||loss.signum()<0)throw new ServiceException("本批投入产出尚未平衡",409);String reason=text(body.get("reason")).trim();if(reason.length()>500)throw new ServiceException("说明最多500字",400);confirmSourceLoss(f,eid,e,loss);jdbc.update("UPDATE metal_production_execution SET status='CLOSED',loss_weight=?,close_reason=?,version=version+1,closed_at=NOW() WHERE id=?",loss,reason,eid);touchBatch(f,e);}
 public void finishReceipt(long f,Map<String,Object> doc){
  if(!Boolean.TRUE.equals(doc.get("finishProcessing")))return;
  if(!Set.of("PROCESS_RAW_IN","SEMI_IN","PRODUCT_IN").contains(text(doc.get("type"))))throw new ServiceException("只有产出入库可声明结束加工",400);
  var e=execution(number(doc.get("executionId")),f,true);var body=new LinkedHashMap<String,Object>();body.put("physicalChecked",doc.get("physicalChecked"));body.put("reason",doc.get("finishReason"));
  BigDecimal remaining=amount(e.get("input_weight")).add(amount(e.get("carry_in_weight"))).subtract(amount(e.get("carry_out_weight"))).subtract(amount(e.get("output_weight"))).subtract(amount(e.get("returned_weight"))).subtract(amount(e.get("recovered_weight")));
  if(doc.get("confirmedLossWeight")==null||amount(doc.get("confirmedLossWeight")).compareTo(remaining)!=0)throw new ServiceException("剩余未处置净重为"+remaining.toPlainString()+"g，请先登记余料还库，或明确核对实际损耗后重提",409);
  if(remaining.signum()>0&&text(doc.get("finishReason")).trim().isEmpty())throw new ServiceException("登记损耗须填写核对说明",400);
  settleExecution(f,number(e.get("id")),e,body);
 }
 private void confirmSourceLoss(long factory,long execution,Map<String,Object> record,BigDecimal loss){
  if(record.get("batch_id")==null)return;
  var materials=new ProductionBatchMaterialService(jdbc);var remaining=materials.remaining(execution);
  if(amount(remaining.get("weight")).compareTo(loss)!=0)throw new ServiceException("确认损耗与实际剩余来源不一致，请核清在制责任",409);
  long quantity=number(remaining.get("quantity"));if(loss.signum()>0||quantity>0)materials.recordLoss(factory,execution,loss,quantity);
 }
 private void touchBatch(long factory,Map<String,Object> execution){
  if(execution.get("batch_id")!=null)jdbc.update("UPDATE metal_production_batch SET version=version+1,update_time=NOW() WHERE factory_id=? AND id=?",factory,execution.get("batch_id"));
 }
 private Map<String,Object> processingResult(long eid,long factory,Map<String,Object> previous){
  var result=view(execution(eid,factory,false));
  if(previous.get("batch_id")!=null)result.put("batchVersion",one("SELECT version FROM metal_production_batch WHERE factory_id=? AND id=?",factory,previous.get("batch_id")).get("version"));
  return result;
 }
 public Map<String,Object> flow(long orderId,Long requested){allow("metal:work-order:query");long f=scope.resolveFactory(requested);var result=new LinkedHashMap<String,Object>();result.put("order",view(order(orderId,f,false)));var items=jdbc.queryForList("SELECT CAST(i.id AS CHAR) id,CAST(product_id AS CHAR) productId,quantity,CAST(COALESCE(i.production_line_id,o.production_line_id) AS CHAR) lineId,COALESCE(i.line_name,o.line_name) lineName,CAST(product_snapshot AS CHAR) product FROM metal_production_order_item i JOIN metal_production_order o ON o.id=i.order_id WHERE i.order_id=? ORDER BY i.sequence_no",orderId);for(var item:items){item.put("product",JSON.parseObject(text(item.get("product"))));item.put("steps",jdbc.queryForList("SELECT CAST(id AS CHAR) id,CAST(process_id AS CHAR) processId,process_name processName,sequence_no sequenceNo,semantic_code semanticCode,output_category outputCategory,measurement_mode measurementMode,JSON_UNQUOTE(JSON_EXTRACT(process_snapshot,'$.loss')) loss,JSON_UNQUOTE(JSON_EXTRACT(process_snapshot,'$.lossUnit')) lossUnit,execution_closed executionClosed FROM metal_production_order_step WHERE item_id=? ORDER BY sequence_no",item.get("id")));}for(var item:items){for(Object raw:(List<?>)item.get("steps")){@SuppressWarnings("unchecked") var step=(Map<String,Object>)raw;step.putAll(stepSummary(number(item.get("id")),step,number(item.get("quantity"))));}}var completedByItem=new HashMap<String,Object>();
 for(var row:completion(orderId))completedByItem.put(text(row.get("orderItemId")),row.get("completedQuantity"));
 for(var item:items)item.put("completedQuantity",completedByItem.getOrDefault(text(item.get("id")),0));
 result.put("items",items);result.put("executions",jdbc.queryForList("SELECT e.*,s.measurement_mode,s.output_category,s.process_name,s.execution_closed step_closed,(SELECT b.number FROM metal_production_batch b WHERE b.factory_id=e.factory_id AND b.id=e.batch_id) batch_number,COALESCE(NULLIF(TRIM(u.nick_name),''),u.user_name,CONCAT('人员#',e.processor_id,'（资料不可用）')) processor_name FROM metal_production_execution e JOIN metal_production_order_step s ON s.id=e.order_step_id LEFT JOIN sys_user u ON u.user_id=e.processor_id AND u.factory_id=e.factory_id WHERE e.factory_id=? AND e.order_id=? ORDER BY e.id",f,orderId).stream().map(this::view).toList());result.put("documents",jdbc.queryForList("SELECT CAST(id AS CHAR) id,number,type,status,CAST(execution_id AS CHAR) executionId,CAST(data AS CHAR) snapshot,create_time createdAt FROM metal_storage_document WHERE factory_id=? AND order_id=? AND deleted=0 ORDER BY id",f,orderId));result.put("events",jdbc.queryForList("SELECT ev.* FROM metal_production_execution_event ev JOIN metal_production_execution e ON e.id=ev.execution_id WHERE ev.factory_id=? AND e.order_id=? ORDER BY ev.id",f,orderId));fillBatchActions(result);result.put("exceptionClosures",jdbc.queryForList("SELECT * FROM metal_production_exception_close WHERE factory_id=? AND order_id=? ORDER BY id",f,orderId));return result;}
 @SuppressWarnings("unchecked")
 private void fillBatchActions(Map<String,Object> flow){
  var executions=(List<Map<String,Object>>)flow.get("executions");var events=(List<Map<String,Object>>)flow.get("events");var documents=(List<Map<String,Object>>)flow.get("documents");var order=(Map<String,Object>)flow.get("order");
  var history=new HashSet<Long>();var effective=new HashSet<Long>();for(var event:events){long id=number(event.get("execution_id"));history.add(id);if(!closed(event.get("reversed")))effective.add(id);}
  var pending=new HashMap<Long,List<Map<String,Object>>>();for(var doc:documents)if(!Set.of("CANCELLED","REVERSED").contains(text(doc.get("status"))))pending.computeIfAbsent(number(doc.get("executionId")),k->new ArrayList<>()).add(doc);
  for(var e:executions){long id=number(e.get("id"));boolean started=history.contains(id);var docs=pending.getOrDefault(id,List.of());String reason=unusedReason(e,effective.contains(id),docs.stream().filter(d->!("REVERSAL".equals(text(d.get("type")))&&"POSTED".equals(text(d.get("status"))))).toList());
   if(!scope.isAdmin()&&number(e.get("processorId"))!=SecurityUtils.getUserId())reason="只能操作本人未开始的加工批次";
   if(Set.of("COMPLETED","EXCEPTION_COMPLETED").contains(text(order.get("status"))))reason="工单已经完工";
   e.put("started",started);e.put("canCancel",reason.isEmpty());e.put("cancelDisabledReason",reason);if(reason.isEmpty())reason=unusedReason(e,started,docs);if(closed(e.get("stepClosed")))reason="工序已完成，不能编辑批次";
   if(e.get("batchId")!=null)reason="统一生产批次的加工计划须随批次管理，不能从旧加工记录入口改写";
   e.put("canEdit",reason.isEmpty());e.put("editDisabledReason",reason);
  }
 }
 static boolean closed(Object value){return Boolean.TRUE.equals(value)||"1".equals(Objects.toString(value,""));}
 private Map<String,Object> stepSummary(long item,Map<String,Object> step,long planned){long stepId=number(step.get("id"));var out=new LinkedHashMap<String,Object>();out.put("plannedQuantity",planned);out.put("completedQuantityKind","WEIGHT".equals(step.get("measurementMode"))?"REFERENCE":"ACTUAL");out.put("executionClosed",closed(step.get("executionClosed")));BigDecimal accepted=BigDecimal.ZERO,inherited=BigDecimal.ZERO,next=BigDecimal.ZERO;long acceptedQ=0,inheritedQ=0,nextQ=0;
  for(var ev:jdbc.queryForList("SELECT ev.quantity,CAST(l.data AS CHAR) line_data FROM metal_production_execution_event ev JOIN metal_production_execution e ON e.id=ev.execution_id JOIN metal_storage_document_line l ON l.id=ev.line_id WHERE e.order_step_id=? AND ev.event_type='OUTPUT' AND ev.reversed=0",stepId)){var line=JSON.parseObject(text(ev.get("line_data")));accepted=accepted.add(amount(line.getOrDefault("actualNetWeight",line.get("netWeight"))));acceptedQ+=number(ev.get("quantity"));}
  for(var ev:jdbc.queryForList("SELECT ev.weight,ev.quantity,ev.stock_id,e.inherited_snapshot FROM metal_production_execution_event ev JOIN metal_production_execution e ON e.id=ev.execution_id JOIN metal_production_order_step s ON s.id=e.order_step_id WHERE e.order_item_id=? AND s.sequence_no>? AND ev.event_type='INPUT' AND ev.reversed=0",item,number(step.get("sequenceNo")))){var refs=JSON.parseArray(text(ev.get("inherited_snapshot")),Map.class);if(refs.stream().anyMatch(x->text(x.get("stockId")).equals(text(ev.get("stock_id"))))){inherited=inherited.add(amount(ev.get("weight")));inheritedQ+=number(ev.get("quantity"));}}
  for(var ev:jdbc.queryForList("SELECT ev.quantity,CAST(l.data AS CHAR) line_data FROM metal_production_execution_event ev JOIN metal_storage_stock st ON st.id=ev.stock_id JOIN metal_storage_document_line l ON l.id=ev.line_id WHERE st.origin_step_id=? AND ev.event_type='INPUT' AND ev.reversed=0",stepId)){var line=JSON.parseObject(text(ev.get("line_data")));next=next.add(amount(line.getOrDefault("sentWeight",line.get("netWeight"))));nextQ+=number(line.getOrDefault("sentQuantity",line.get("quantity")));}
  var available=jdbc.queryForMap("SELECT COALESCE(SUM(net_weight),0) weight,COALESCE(SUM(quantity),0) quantity FROM metal_storage_stock WHERE origin_step_id=?",stepId);var running=jdbc.queryForMap("SELECT COALESCE(SUM(input_weight+carry_in_weight-carry_out_weight-output_weight-returned_weight-recovered_weight-COALESCE(loss_weight,0)),0) weight,COALESCE(SUM(status='OPEN'),0) batches,COALESCE(SUM(CASE WHEN status='OPEN' THEN GREATEST(input_quantity+carry_in_quantity-carry_out_quantity-output_quantity-COALESCE((SELECT SUM(ev.quantity) FROM metal_production_execution_event ev WHERE ev.factory_id=metal_production_execution.factory_id AND ev.execution_id=metal_production_execution.id AND ev.reversed=0 AND ev.event_type IN ('RETURN','RECOVERY')),0),0) ELSE 0 END),0) quantity FROM metal_production_execution WHERE order_step_id=?",stepId);
  out.put("acceptedWeight",accepted.setScale(2).toPlainString());out.put("acceptedQuantity",acceptedQ);out.put("inheritedWeight",inherited.setScale(2).toPlainString());out.put("inheritedQuantity",inheritedQ);out.put("nextIssuedWeight",next.setScale(2).toPlainString());out.put("nextIssuedQuantity",nextQ);out.put("availableWeight",amount(available.get("weight")).toPlainString());out.put("availableQuantity",number(available.get("quantity")));out.put("inProcessWeight",amount(running.get("weight")).toPlainString());out.put("openBatchCount",number(running.get("batches")));out.put("inProcessQuantity","PIECE".equals(step.get("measurementMode"))?number(running.get("quantity")):null);return out;
 }
 Map<String,Object> view(Map<String,Object> row){var result=new LinkedHashMap<String,Object>();for(var entry:row.entrySet()){String[] pieces=entry.getKey().split("_");StringBuilder key=new StringBuilder(pieces[0]);for(int n=1;n<pieces.length;n++)key.append(Character.toUpperCase(pieces[n].charAt(0))).append(pieces[n].substring(1));Object v=entry.getValue();if(entry.getKey().equals("shortage_materials"))v=v==null?List.of():JSON.parseArray(v.toString());else if(v instanceof BigDecimal decimal)v=decimal.setScale(2).toPlainString();else if(v instanceof java.time.LocalDateTime dateTime)v=dateTime.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));else if(v instanceof java.sql.Timestamp timestamp)v=timestamp.toLocalDateTime().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));else if(v instanceof java.time.LocalDate date)v=date.toString();else if(v instanceof java.sql.Date date)v=date.toLocalDate().toString();else if(entry.getKey().equals("id")||entry.getKey().endsWith("_id"))v=v==null?null:v.toString();result.put(key.toString(),v);}if(row.containsKey("order_step_id")){result.put("completedQuantityKind","WEIGHT".equals(row.get("measurement_mode"))?"REFERENCE":"ACTUAL");}return result;}
 @Transactional(readOnly=true)
 public Map<String,Object> report(long orderId,Long requested){var sources=new ProductionSourceBalances(jdbc);allow("metal:work-order:query");long f=scope.resolveFactory(requested);var order=order(orderId,f,false);List<Map<String,Object>> rows=new ArrayList<>();var totals=new LinkedHashMap<String,BigDecimal>();for(String key:List.of("inputWeight","outputWeight","returnedWeight","recoveredWeight","lossWeight"))totals.put(key,BigDecimal.ZERO);for(var e:jdbc.queryForList("SELECT e.*,s.measurement_mode,s.output_category,(SELECT b.number FROM metal_production_batch b WHERE b.factory_id=e.factory_id AND b.id=e.batch_id) batch_number FROM metal_production_execution e JOIN metal_production_order_step s ON s.id=e.order_step_id WHERE e.order_id=? AND e.factory_id=? ORDER BY e.id",orderId,f)){var row=view(e);boolean known=e.get("batch_id")!=null;if(!known)throw new ServiceException("Unbatched execution is unsupported",409);row.put("sourceCompositionKnown",known);if(known){var net=sources.net(number(e.get("id")));BigDecimal customer=net.get(0),factory=net.get(1);row.put("customerInputWeight",customer.toPlainString());row.put("factoryInputWeight",factory.toPlainString());if(e.get("loss_weight")!=null){var split=sources.loss(number(e.get("id")),amount(e.get("loss_weight")));row.put("customerLossWeight",split.get(0).toPlainString());row.put("factoryLossWeight",split.get(1).toPlainString());}else{row.put("customerLossWeight",null);row.put("factoryLossWeight",null);}}else{for(String key:List.of("customerInputWeight","factoryInputWeight","customerLossWeight","factoryLossWeight"))row.put(key,null);}rows.add(row);for(String key:totals.keySet())totals.put(key,totals.get(key).add(amount(row.get(key))));}var totalView=new LinkedHashMap<String,String>();totals.forEach((k,v)->totalView.put(k,v.setScale(2).toPlainString()));return Map.of("orderId",Long.toString(orderId),"status",order.get("status"),"executions",rows,"stageTotals",totalView,"orderTotals",orderBalance(orderId),"notices",List.of("逐工序加工量单独汇总；整单投入已扣除本单中间周转重复量","参考完工件数与实际库存件数分列；损耗不自动冲减材料债务"));}

 private Map<String,Object> orderBalance(long orderId){
  Map<String,BigDecimal> totals=new LinkedHashMap<>();for(String k:List.of("externalInputWeight","externalRawInputWeight","inheritedSemiInputWeight","finalOutputWeight","originalReturnWeight","recoveredWeight","lossWeight","inProcessWeight","intermediateStockWeight","handoverLossWeight","externalIssueHandoverLossWeight","transferredToOtherOrdersWeight","intermediateDispatchWeight"))totals.put(k,BigDecimal.ZERO);
  long externalInputQuantity=0,inheritedSemiInputQuantity=0,finalOutputQuantity=0,referenceCompletedQuantity=0;
  var events=jdbc.queryForList("SELECT ev.*,e.order_id,s.output_category,s.measurement_mode,src.order_id source_order_id,st.category stock_category,st.origin_order_id stock_origin_order_id,CAST(l.data AS CHAR) line_data FROM metal_production_execution_event ev JOIN metal_production_execution e ON e.id=ev.execution_id JOIN metal_production_order_step s ON s.id=e.order_step_id LEFT JOIN metal_production_execution src ON src.id=ev.source_execution_id LEFT JOIN metal_storage_stock st ON st.id=ev.stock_id JOIN metal_storage_document_line l ON l.id=ev.line_id WHERE e.order_id=? AND ev.reversed=0 ORDER BY ev.id",orderId);
  for(var ev:events){var line=JSON.parseObject(text(ev.get("line_data")));String event=text(ev.get("event_type"));BigDecimal physical=amount(line.getOrDefault("actualNetWeight",line.get("netWeight"))),sent=amount(line.getOrDefault("sentWeight",line.get("netWeight"))),weight=amount(ev.get("weight"));BigDecimal handover=sent.subtract(physical).max(BigDecimal.ZERO);
   if(event.equals("INPUT")){if(number(ev.get("stock_origin_order_id"))==orderId)add(totals,"handoverLossWeight",handover);else{add(totals,"externalInputWeight",weight);add(totals,"externalIssueHandoverLossWeight",handover);externalInputQuantity+=number(ev.get("quantity"));if("SEMI".equals(ev.get("stock_category"))){add(totals,"inheritedSemiInputWeight",weight);inheritedSemiInputQuantity+=number(ev.get("quantity"));}else add(totals,"externalRawInputWeight",weight);}}
   else{add(totals,"handoverLossWeight",handover);if(event.equals("OUTPUT")&&"PRODUCT".equals(ev.get("output_category"))){add(totals,"finalOutputWeight",physical);if("WEIGHT".equals(ev.get("measurement_mode")))referenceCompletedQuantity+=number(ev.get("quantity"));else finalOutputQuantity+=number(ev.get("quantity"));}else if(event.equals("RETURN")&&number(ev.get("stock_origin_order_id"))!=orderId)add(totals,"originalReturnWeight",physical);else if(event.equals("RECOVERY"))add(totals,"recoveredWeight",physical);}
  }
  for(var e:jdbc.queryForList("SELECT input_weight,output_weight,returned_weight,recovered_weight,loss_weight,carry_in_weight,carry_out_weight FROM metal_production_execution WHERE order_id=?",orderId)){BigDecimal loss=amount(e.get("loss_weight"));add(totals,"lossWeight",loss);add(totals,"inProcessWeight",amount(e.get("input_weight")).add(amount(e.get("carry_in_weight"))).subtract(amount(e.get("carry_out_weight"))).subtract(amount(e.get("output_weight"))).subtract(amount(e.get("returned_weight"))).subtract(amount(e.get("recovered_weight"))).subtract(loss));}
  totals.put("intermediateStockWeight",jdbc.queryForObject("SELECT COALESCE(SUM(st.net_weight),0) FROM metal_storage_stock st JOIN metal_storage_document d ON d.id=st.origin_document_id WHERE st.origin_order_id=? AND st.category IN ('RAW','SEMI') AND d.type IN ('PROCESS_RAW_IN','SEMI_IN','RAW_RETURN') AND d.execution_id IS NOT NULL",BigDecimal.class,orderId));
  for(var row:jdbc.queryForList("SELECT CAST(l.data AS CHAR) line_data,ev.line_id FROM metal_production_execution_event ev JOIN metal_production_execution e ON e.id=ev.execution_id JOIN metal_storage_stock st ON st.id=ev.stock_id JOIN metal_storage_document_line l ON l.id=ev.line_id WHERE st.origin_order_id=? AND e.order_id<>? AND ev.event_type='INPUT' AND ev.reversed=0",orderId,orderId)){var line=JSON.parseObject(text(row.get("line_data")));BigDecimal transferred=amount(line.getOrDefault("sentWeight",line.get("netWeight")));
   for(var returned:jdbc.queryForList("SELECT DISTINCT r.id,CAST(r.result AS CHAR) result FROM metal_storage_return_allocation ra JOIN metal_storage_issue_allocation a ON a.id=ra.issue_allocation_id JOIN metal_storage_event r ON r.id=ra.event_id WHERE a.line_id=? AND r.reversed_by IS NULL",row.get("line_id")))transferred=transferred.subtract(amount(JSON.parseObject(text(returned.get("result"))).get("receivedWeight")));
   add(totals,"transferredToOtherOrdersWeight",transferred);
  }
  for(var row:jdbc.queryForList("SELECT CAST(e.result AS CHAR) result FROM metal_storage_event e JOIN metal_storage_entry entry ON entry.event_id=e.id AND entry.ledger='PHYSICAL' JOIN metal_storage_stock st ON st.id=entry.stock_id WHERE st.origin_order_id=? AND st.category IN ('RAW','SEMI') AND e.action='DISPATCH' AND e.reversed_by IS NULL",orderId)){
   var dispatch=JSON.parseObject(text(row.get("result")));BigDecimal received=amount(dispatch.get("receivedWeight"));add(totals,"intermediateDispatchWeight",received);add(totals,"handoverLossWeight",amount(dispatch.get("sentWeight")).subtract(received));
  }
  BigDecimal balance=totals.get("externalInputWeight");for(String k:List.of("finalOutputWeight","originalReturnWeight","recoveredWeight","lossWeight","inProcessWeight","intermediateStockWeight","handoverLossWeight","transferredToOtherOrdersWeight","intermediateDispatchWeight"))balance=balance.subtract(totals.get(k));totals.put("balanceDifferenceWeight",balance);
  var result=new LinkedHashMap<String,Object>();totals.forEach((k,v)->result.put(k,v.setScale(2).toPlainString()));result.put("externalInputQuantity",externalInputQuantity);result.put("inheritedSemiInputQuantity",inheritedSemiInputQuantity);result.put("finalOutputQuantity",finalOutputQuantity);result.put("referenceCompletedQuantity",referenceCompletedQuantity);return result;
 }
 private static void add(Map<String,BigDecimal> totals,String key,BigDecimal value){totals.put(key,totals.get(key).add(value));}
 private static long documentQuantity(Object value,String field){
  if(text(value).isBlank())return 0;
  return integer(value, field + "须为整数");
 }
 static long productionQuantity(String type,Map<String,Object> execution,Map<String,Object> line){
  if(type.equals("PRODUCT_IN")&&"WEIGHT".equals(execution.get("measurement_mode"))){long value=documentQuantity(line.get("referenceQuantity"),"参考完工件数");if(value<=0||value>Integer.MAX_VALUE)throw new ServiceException("按重成品须填写正整数参考完工件数，不能从重量推算",400);return value;}
  long value=documentQuantity(line.getOrDefault("actualQuantity",line.get("quantity")),"件数");
  if(Set.of("PROCESS_RAW_IN","SEMI_IN","PRODUCT_IN").contains(type)&&"WEIGHT".equals(execution.get("measurement_mode"))&&value!=0)throw new ServiceException("计重工序不接受件数，请清空件数后重试",400);
  if(Set.of("PROCESS_RAW_IN","SEMI_IN","PRODUCT_IN").contains(type)&&"PIECE".equals(execution.get("measurement_mode"))&&(value<=0||value>Integer.MAX_VALUE))throw new ServiceException("计件工序请填写范围内的正整数件数",400);
  return value;
 }
 static boolean validDocumentWeight(String type,Map<String,Object> line){BigDecimal received=documentWeight(type,line);return type.equals("PRODUCTION_OUT")?received.signum()>=0&&amount(line.getOrDefault("sentWeight",line.get("netWeight"))).signum()>0:received.signum()>0;}
 static BigDecimal documentWeight(String type,Map<String,Object> line){return type.equals("PRODUCTION_OUT")?amount(line.getOrDefault("actualNetWeight",line.get("netWeight"))):amount(line.getOrDefault("sentWeight",line.getOrDefault("actualNetWeight",line.get("netWeight"))));}
 private List<BigDecimal> netSources(long executionId){return new ProductionSourceBalances(jdbc).net(executionId);}
 static List<BigDecimal> proportion(BigDecimal amount,BigDecimal customer,BigDecimal factory){if(customer.add(factory).signum()<=0)throw new ServiceException("产出缺少已确认投入来源",409);BigDecimal total=customer.add(factory),exact=amount.multiply(customer).divide(total,20,RoundingMode.DOWN),a=exact.setScale(2,RoundingMode.DOWN),b=amount.multiply(factory).divide(total,20,RoundingMode.DOWN).setScale(2,RoundingMode.DOWN),rest=amount.subtract(a).subtract(b);BigDecimal remA=exact.subtract(a),remB=amount.multiply(factory).divide(total,20,RoundingMode.DOWN).subtract(b);if(remA.compareTo(remB)>=0)a=a.add(rest);else b=b.add(rest);return List.of(a,b);}
 private String routeCoverageError(long orderId){for(var step:jdbc.queryForList("SELECT s.*,i.quantity FROM metal_production_order_step s JOIN metal_production_order_item i ON i.id=s.item_id WHERE i.order_id=? ORDER BY i.sequence_no,s.sequence_no",orderId)) {
   String reason = stepCoverageError(step);
   if (reason != null) { return reason; }
  }
  return null;
 }
 private String stepCoverageError(Map<String,Object> step){var own=jdbc.queryForMap("SELECT COUNT(DISTINCT CASE WHEN ev.id IS NOT NULL THEN e.id END) batches,COALESCE(SUM(ev.quantity),0) quantity FROM metal_production_execution e LEFT JOIN metal_production_execution_event ev ON ev.factory_id=e.factory_id AND ev.execution_id=e.id AND ev.event_type='OUTPUT' AND ev.reversed=0 WHERE e.order_step_id=? AND e.status IN ('CLOSED','SPLIT_TRANSFERRED') AND (e.input_weight>0 OR e.carry_in_weight>0)",step.get("id"));long inherited=0;boolean adopted=false;for(var use:jdbc.queryForList("SELECT e.inherited_snapshot,ev.stock_id,ev.quantity,ev.weight FROM metal_production_execution e JOIN metal_production_execution_event ev ON ev.execution_id=e.id AND ev.event_type='INPUT' AND ev.reversed=0 JOIN metal_production_order_step target ON target.id=e.order_step_id WHERE e.order_item_id=? AND target.sequence_no>?",step.get("item_id"),step.get("sequence_no"))){var snapshots=JSON.parseArray(text(use.get("inherited_snapshot")),Map.class);if(snapshots.stream().anyMatch(x->text(x.get("stockId")).equals(text(use.get("stock_id"))))){adopted=true;inherited+=number(use.get("quantity"));}}if(number(own.get("batches"))==0&&!adopted)return "尚有未执行且未明确承接的必需工序";if(("PIECE".equals(step.get("measurement_mode"))||"PRODUCT".equals(step.get("output_category")))&&number(own.get("quantity"))+inherited<number(step.get("quantity")))return "部分工序完成或承接数量不足，不能正常完工";return null;}
 public void reverseDocument(Long f,Map<String,Object> doc){Long eid=id(doc.get("executionId"));if(eid==null)return;var e=execution(eid,f,true);if(!"OPEN".equals(e.get("status")))throw new ServiceException("已结算执行批次须先处理结算，不能直接冲销",409);long document=Objects.requireNonNull(id(doc.get("id")));var events=jdbc.queryForList("SELECT * FROM metal_production_execution_event WHERE factory_id=? AND document_id=? AND reversed=0 FOR UPDATE",f,document);if(events.isEmpty())return;if(events.stream().anyMatch(r->"INPUT".equals(r.get("event_type")))&&jdbc.queryForObject("SELECT COUNT(*) FROM metal_production_execution_event WHERE execution_id=? AND reversed=0 AND event_type<>'INPUT'",Integer.class,eid)>0)throw new ServiceException("领料已有产出或退料，不能直接冲销",409);for(var ev:events){String type=text(ev.get("event_type"));if(type.equals("OUTPUT")&&jdbc.queryForObject("SELECT COUNT(*) FROM metal_production_execution_event WHERE event_type='INPUT' AND reversed=0 AND stock_id=?",Integer.class,ev.get("stock_id"))>0)throw new ServiceException("产出已被后续领用，须先逆序处理下游",409);String column=switch(type){case "INPUT"->"input_weight";case "OUTPUT"->"output_weight";case "RETURN"->"returned_weight";case "RECOVERY"->"recovered_weight";default->throw new ServiceException("执行事件无效",409);};String qty=type.equals("INPUT")?"input_quantity":type.equals("OUTPUT")?"output_quantity":null;if(qty==null)jdbc.update("UPDATE metal_production_execution SET "+column+"="+column+"-?,version=version+1 WHERE id=?",ev.get("weight"),eid);else jdbc.update("UPDATE metal_production_execution SET "+column+"="+column+"-?,"+qty+"="+qty+"-?,version=version+1 WHERE id=?",ev.get("weight"),ev.get("quantity"),eid);}jdbc.update("UPDATE metal_production_execution_event SET reversed=1 WHERE factory_id=? AND document_id=?",f,document);touchBatch(f,e);}
 public static List<BigDecimal> allocateLoss(BigDecimal loss,BigDecimal customer,BigDecimal factory){BigDecimal total=customer.add(factory);if(loss.signum()<0||customer.signum()<0||factory.signum()<0||loss.compareTo(total)>0)throw new ServiceException("损耗分配基数无效",409);if(total.signum()==0)return List.of(BigDecimal.ZERO.setScale(2),BigDecimal.ZERO.setScale(2));BigDecimal exactCustomer=loss.multiply(customer).divide(total,20,RoundingMode.DOWN),exactFactory=loss.multiply(factory).divide(total,20,RoundingMode.DOWN),a=exactCustomer.setScale(2,RoundingMode.DOWN),b=exactFactory.setScale(2,RoundingMode.DOWN),rest=loss.subtract(a).subtract(b);if(rest.signum()>0){if(exactCustomer.subtract(a).compareTo(exactFactory.subtract(b))>=0)a=a.add(rest);else b=b.add(rest);}return List.of(a,b);}
 @Transactional(rollbackFor=Exception.class)
 public Map<String,Object> completeStep(long orderId,long stepId,Map<String,Object> body){allow("metal:work-order:execute");long f=scope.resolveFactory(id(body.get("factoryId")));scope.lockFactories(List.of(f));String action="complete-step:"+orderId+":"+stepId;var previous=replay(f,body,action);if(previous!=null)return previous;var order=order(orderId,f,true);active(order);version(order,body.get("version"));var step=one("SELECT s.*,i.quantity FROM metal_production_order_step s JOIN metal_production_order_item i ON i.id=s.item_id WHERE s.id=? AND i.order_id=? FOR UPDATE",stepId,orderId);if(closed(step.get("execution_closed")))throw new ServiceException("工序已完成",409);if(hasOpenExecutions("order_step_id=?",stepId)||jdbc.queryForObject("SELECT COUNT(*) FROM metal_storage_document d JOIN metal_production_execution e ON e.id=d.execution_id WHERE e.order_step_id=? AND d.deleted=0 AND d.status IN ('DRAFT','PENDING_REVIEW','RETURNED')",Integer.class,stepId)>0)throw new ServiceException("工序仍有未结算批次或待处理单据",409);String coverage=stepCoverageError(step);if(coverage!=null){throw new ServiceException(coverage,409);}jdbc.update("UPDATE metal_production_order_step SET execution_closed=1 WHERE id=?",stepId);jdbc.update("UPDATE metal_production_order SET version=version+1,update_time=NOW() WHERE id=?",orderId);return remember(f,body,action,Map.of("orderId",Long.toString(orderId),"stepId",Long.toString(stepId),"executionClosed",true,"orderVersion",number(order.get("version"))+1));}
 private void noOpenWork(long orderId){
  String reason = openWorkError(orderId, true);
  if (reason != null) { throw new ServiceException(reason, 409); }
 }
 private String openWorkError(long orderId,boolean lock){
  if(!jdbc.queryForList("SELECT b.id FROM metal_production_batch b WHERE b.order_id=? AND b.lifecycle='ACTIVE' AND NOT EXISTS(SELECT 1 FROM metal_production_execution e WHERE e.factory_id=b.factory_id AND e.batch_id=b.id)"+(lock?" FOR UPDATE":""),orderId).isEmpty())return "仍有未领料的手工计划批次，请先核对或取消后完工";
  if(hasOpenExecutions("order_id=?",orderId)||jdbc.queryForObject("SELECT COUNT(*) FROM metal_storage_document WHERE order_id=? AND deleted=0 AND status IN ('DRAFT','PENDING_REVIEW','RETURNED')",Integer.class,orderId)>0)return "存在未结束批次或待处理单据，不能完工";
  return null;
 }
 boolean productionIssueAllowed(long orderId,String status){
  if(!Set.of("CREATED","IN_PROGRESS").contains(status))return false;
  if (openWorkError(orderId, false) != null || routeCoverageError(orderId) != null) { return true; }
   var quantities=completion(orderId);
   return quantities.isEmpty()||quantities.stream().anyMatch(r->number(r.get("completedQuantity"))<number(r.get("plannedQuantity")));
 }
 private List<Map<String,Object>> completion(long orderId){return jdbc.queryForList("SELECT CAST(i.id AS CHAR) orderItemId,i.quantity plannedQuantity,COALESCE(SUM(CASE WHEN s.output_category='PRODUCT' THEN ev.quantity ELSE 0 END),0) completedQuantity FROM metal_production_order_item i LEFT JOIN metal_production_execution e ON e.order_item_id=i.id AND e.status IN ('OPEN','CLOSED','SPLIT_TRANSFERRED') LEFT JOIN metal_production_order_step s ON s.id=e.order_step_id LEFT JOIN metal_production_execution_event ev ON ev.factory_id=e.factory_id AND ev.execution_id=e.id AND ev.event_type='OUTPUT' AND ev.reversed=0 WHERE i.order_id=? GROUP BY i.id,i.quantity ORDER BY i.id",orderId);}
 @Transactional(rollbackFor=Exception.class)
 public Map<String,Object> complete(long orderId,Map<String,Object> body){allow("metal:work-order:execute");long f=scope.resolveFactory(id(body.get("factoryId")));scope.lockFactories(List.of(f));var prior=replay(f,body,"complete:"+orderId);if(prior!=null)return prior;var order=order(orderId,f,true);active(order);version(order,body.get("version"));noOpenWork(orderId);String coverage=routeCoverageError(orderId);if(coverage!=null){throw new ServiceException(coverage,409);}var rows=completion(orderId);if(rows.stream().anyMatch(r->number(r.get("completedQuantity"))<number(r.get("plannedQuantity"))))throw new ServiceException("成品数量未达到各产品组计划，请处理差额或申请异常完工",409);jdbc.update("UPDATE metal_production_batch SET lifecycle='COMPLETED',version=version+1,update_time=NOW() WHERE order_id=? AND lifecycle='ACTIVE'",orderId);jdbc.update("UPDATE metal_production_order_step s JOIN metal_production_order_item i ON i.id=s.item_id SET s.execution_closed=1 WHERE i.order_id=?",orderId);jdbc.update("UPDATE metal_production_order SET status='COMPLETED',completed_at=NOW(),version=version+1 WHERE id=?",orderId);return remember(f,body,"complete:"+orderId,Map.of("orderId",Long.toString(orderId),"status","COMPLETED"));}
 @Transactional(rollbackFor=Exception.class)
 public Map<String,Object> requestExceptional(long orderId,Map<String,Object> body){allow("metal:work-order:exception-close");long f=scope.resolveFactory(id(body.get("factoryId")));scope.lockFactories(List.of(f));var prior=replay(f,body,"exception:"+orderId);if(prior!=null)return prior;var order=order(orderId,f,true);active(order);version(order,body.get("version"));noOpenWork(orderId);String reason=text(body.get("reason")).trim();Long reviewer=id(body.get("reviewerId"));if(reason.isEmpty()||reason.length()>500||reviewer==null||reviewer.equals(SecurityUtils.getUserId()))throw new ServiceException("异常完工须填写原因并选择另一位审批人",400);StorageSupport.reviewer(jdbc,f,reviewer,SecurityUtils.getUserId(),"metal:work-order:exception-review");if(jdbc.queryForObject("SELECT COUNT(*) FROM metal_production_exception_close WHERE order_id=? AND status='PENDING'",Integer.class,orderId)>0)throw new ServiceException("已有待审批异常完工申请",409);long close=insert("INSERT INTO metal_production_exception_close(factory_id,order_id,applicant_id,reviewer_id,reason,summary_snapshot) VALUES(?,?,?,?,?,?)",f,orderId,SecurityUtils.getUserId(),reviewer,reason,JSON.toJSONString(completion(orderId)));return remember(f,body,"exception:"+orderId,Map.of("id",Long.toString(close),"status","PENDING"));}
 @Transactional(rollbackFor=Exception.class)
 public Map<String,Object> reviewExceptional(long orderId,long closeId,Map<String,Object> body){allow("metal:work-order:exception-review");long f=scope.resolveFactory(id(body.get("factoryId")));scope.lockFactories(List.of(f));var prior=replay(f,body,"review-exception:"+closeId);if(prior!=null)return prior;var order=order(orderId,f,true);active(order);var close=one("SELECT * FROM metal_production_exception_close WHERE id=? AND factory_id=? AND order_id=? FOR UPDATE",closeId,f,orderId);version(close,body.get("version"));if(!"PENDING".equals(close.get("status"))||number(close.get("applicant_id"))==SecurityUtils.getUserId()||number(close.get("reviewer_id"))!=SecurityUtils.getUserId())throw new ServiceException("仅指定的不同审批人可处理申请",403);String reason=text(body.get("reason")).trim();boolean approve=Boolean.TRUE.equals(body.get("approve"));if(reason.length()>500||(!approve&&reason.isEmpty()))throw new ServiceException("退回须填写原因，最多500字",400);if(approve){noOpenWork(orderId);if(!JSON.toJSON(completion(orderId)).equals(JSON.parse(text(close.get("summary_snapshot")))))throw new ServiceException("完工数量已变化，请重新申请",409);jdbc.update("UPDATE metal_production_order SET status='EXCEPTION_COMPLETED',completed_at=NOW(),version=version+1 WHERE id=?",orderId);}jdbc.update("UPDATE metal_production_exception_close SET status=?,review_remark=?,review_time=NOW(),version=version+1 WHERE id=?",approve?"APPROVED":"REJECTED",reason,closeId);return remember(f,body,"review-exception:"+closeId,Map.of("id",Long.toString(closeId),"status",approve?"APPROVED":"REJECTED"));}
}
