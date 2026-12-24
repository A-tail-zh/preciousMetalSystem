package com.ruoyi.metal.service;
import java.util.*;import java.math.BigDecimal;import org.springframework.stereotype.Service;import org.springframework.jdbc.core.JdbcTemplate;import org.springframework.transaction.annotation.Transactional;import com.alibaba.fastjson2.JSON;import com.ruoyi.common.exception.ServiceException;import com.ruoyi.metal.security.FactoryScope;import com.ruoyi.metal.catalog.WarehouseRequests.Line;
@Service public class WarehouseImportService {
 private final JdbcTemplate jdbc;private final FactoryScope scope;private final SemiFlowService semi;
 public WarehouseImportService(JdbcTemplate j,FactoryScope s){jdbc=j;scope=s;semi=new SemiFlowService(j,s);}
 /** 与入库选择框使用同一套有效基础资料，为模板提供可直接复制的ID。 */
 @Transactional(readOnly=true)
 public List<Map<String,Object>> templateReferences(String type){return templateReferences(type,null);}
 public List<Map<String,Object>> templateReferences(String type,Long requested){
  Long factory=scope.resolveFactory(requested);
  if(Set.of("RAW_IN","PROCESS_RAW_RETURN","RAW_PROCESS_IN").contains(type))return jdbc.queryForList("SELECT CAST(m.material_id AS CHAR) id,m.material_code code,m.material_name name,m.material_type,m.metal_type_id,t.name metal_type_name,m.specification FROM metal_material m JOIN metal_type t ON t.metal_type_id=m.metal_type_id WHERE m.del_flag='0' AND m.factory_id=? AND t.factory_id=m.factory_id ORDER BY m.material_id",factory);
  if(Set.of("SEMI_IN","FINISHED_IN","RAW_PROCESS_IN").contains(type))return jdbc.queryForList("SELECT CAST(product_id AS CHAR) id,product_code code,product_name name,specification FROM metal_product WHERE del_flag='0' AND factory_id=? ORDER BY product_id",factory);
  throw new ServiceException("参考资料仅支持入库类型");
 }
 @Transactional(readOnly=true)
 public List<WarehouseTemplateLayout.Column> templateColumns(String type,Long factoryId,Long batchId){
  scope.check(factoryId);
  if(batchId==null||!Set.of("RAW_PROCESS_IN","RAW_RETURN").contains(type))return "RAW_RETURN".equals(type)?WarehouseTemplateLayout.raw(type):WarehouseTemplateLayout.inbound(type,batchId!=null);
  var batch=one("SELECT b.*,i.product_id,CAST(i.product_snapshot AS CHAR) product_snapshot FROM metal_process_batch b JOIN metal_work_order_item i ON i.item_id=b.item_id WHERE b.batch_id=?",batchId);
  if(!Objects.equals(id(batch.get("factory_id")),factoryId))throw new ServiceException("批次不属于当前工厂",403);
  if("RAW_RETURN".equals(type)){
   var sources=jdbc.queryForList("SELECT l.* FROM metal_warehouse_order_line l JOIN metal_warehouse_order o ON o.order_id=l.order_id WHERE o.batch_id=? AND o.type='PRODUCTION_OUT' AND o.status='POSTED' AND l.category='RAW'",batchId);
   InventoryMeasurement.enrich(jdbc,sources);
   return WarehouseTemplateLayout.raw(type,sources.stream().anyMatch(source->!InventoryMeasurement.weight(source)));
  }
  boolean configurable=batch.get("product_id")!=null&&MeasurementPolicy.configurable(JSON.parseObject(Objects.toString(batch.get("product_snapshot"),"{}")));
  return WarehouseTemplateLayout.inbound(type,true,configurable?SemiMeasurementRules.mode(batch.get("measurement_mode")):"WEIGHT",configurable);
 }
 public List<Map<String,Object>> customerReferences(Long factoryId){scope.check(factoryId);return new RawInventoryCustomers(jdbc).options(factoryId);}
 public record Input(Long factoryId,Long warehouseId,String type,Long workOrderId,Long itemId,Long processId,List<Line> lines,Map<String,Object> file,Long batchId){public Input(Long factoryId,Long warehouseId,String type,Long workOrderId,Long itemId,Long processId,List<Line> lines,Map<String,Object> file){this(factoryId,warehouseId,type,workOrderId,itemId,processId,lines,file,null);}}
 private Map<String,Object> one(String query,Object...args){var rows=jdbc.queryForList(query,args);if(rows.isEmpty())throw new ServiceException("关联记录不存在或已停用");return rows.get(0);}
 private Long id(Object value){return value==null?null:Long.valueOf(value.toString());}
 public final class Inspection {
  private final Input input;
  private final boolean newBatch;
  private final Map<Integer, Map<String,Object>> traces;
  private int sheetRow;
  private List<Integer> relatedRows = List.of();

  private Inspection(Input input, boolean newBatch, Map<Integer, Map<String,Object>> traces) {
   this.input = input;
   this.newBatch = newBatch;
   this.traces = traces;
  }
  public List<Map<String,Object>> readRows() {
   return inspect(this);
  }
  public int sheetRow() {
   return relatedRows.isEmpty() ? sheetRow : relatedRows.get(0);
  }
  public String errorMessage(String detail, java.util.function.IntUnaryOperator displayRow) {
   if (!relatedRows.isEmpty()) {
    return "第" + relatedRows.stream().map(displayRow::applyAsInt).toList() + "行，" + detail;
   }
   return sheetRow == 0 ? detail : "第" + displayRow.applyAsInt(sheetRow) + "行：" + detail;
  }
 }
 @FunctionalInterface
 public interface Reader {
  Result read(Inspection inspection);
 }
 public record Result(List<Map<String,Object>> rows, int sheetRow, String error, Integer code) {
  public List<Map<String,Object>> requireRows() {
   if (error != null) {
    throw new ServiceException(error, code);
   }
   return rows;
  }
 }
 @Transactional(readOnly=true)
 public List<Map<String,Object>> preview(Input input, boolean newBatch, Reader reader) {
  return reader.read(new Inspection(input, newBatch, null)).requireRows();
 }
 Result inspectGroup(Input input, boolean newBatch, Map<Integer, Map<String,Object>> traces, Reader reader) {
  return reader.read(new Inspection(input, newBatch, traces));
 }
 private List<Map<String,Object>> inspect(Inspection inspection) {
  Input input = inspection.input;
  boolean newBatch = inspection.newBatch;
  if (newBatch) {
   if (!"PRODUCTION_OUT".equals(input.type()) || input.batchId() != null) {
    throw new ServiceException("新批导入须选择生产出库且不关联旧批次");
   }
   scope.check(input.factoryId());
   new ContinuousBatchPlanning(jdbc,scope).requireNew(input.itemId(),input.processId());
  }
  List<Line> normalized = new ArrayList<>(input.lines().size());
  for (Line line : input.lines()) {
   inspection.sheetRow = normalized.size() + 2;
   normalized.add(WarehousePrecision.line(line));
  }
  inspection.sheetRow = 0;
  input=new Input(input.factoryId(),input.warehouseId(),input.type(),input.workOrderId(),input.itemId(),input.processId(),normalized,input.file(),input.batchId());
  scope.check(input.factoryId());if(!Set.of("PRODUCTION_OUT","PRODUCT_OUT","EXCHANGE_OUT","SEMI_OUT","RAW_IN","RAW_PROCESS_IN","FINISHED_IN","SEMI_IN","PROCESS_RAW_RETURN","RAW_RETURN","SEMI_RETURN","PRODUCT_RETURN").contains(input.type()))throw new ServiceException("请选择有效单据类型");
  var warehouse=one("SELECT factory_id,status FROM metal_warehouse WHERE warehouse_id=? AND del_flag='0'",input.warehouseId());if(!Objects.equals(id(warehouse.get("factory_id")),input.factoryId())||!"0".equals(warehouse.get("status")))throw new ServiceException("库房不属于本厂或已停用",403);
  if(input.workOrderId()!=null&&!Set.of("PRODUCTION_OUT","RAW_RETURN","SEMI_RETURN","PROCESS_RAW_RETURN","FINISHED_IN","SEMI_IN","RAW_PROCESS_IN").contains(input.type()))throw new ServiceException("该单据类型不能绑定生产工单");
  Long binding=null;Map<String,Object> step=null;if(input.workOrderId()!=null){var work=one("SELECT factory_id,status FROM metal_work_order WHERE work_order_id=? AND del_flag='0'",input.workOrderId());if(!Objects.equals(id(work.get("factory_id")),input.factoryId()))throw new ServiceException("工单不属于本厂",403);if(!Set.of("WAITING_MATERIAL","IN_PROGRESS").contains(work.get("status")))throw new ServiceException("请选择待领料或生产中的工单");step=one("SELECT s.*,i.product_id,i.material_id,i.work_order_id,COALESCE(i.material_snapshot,i.product_snapshot) product_snapshot,w.processing_policy_version FROM metal_work_order_step s JOIN metal_work_order_item i ON i.item_id=s.item_id JOIN metal_work_order w ON w.work_order_id=i.work_order_id WHERE s.item_id=? AND s.process_id=?",input.itemId(),input.processId());if(!Objects.equals(id(step.get("work_order_id")),input.workOrderId()))throw new ServiceException("产品明细不属于生产工单");var batches=jdbc.queryForList("SELECT batch_id FROM metal_process_batch WHERE item_id=? AND process_id=? AND status='OPEN'",input.itemId(),input.processId());binding=newBatch?null:BatchCompletionRules.selectBatch(batches.stream().map(b->id(b.get("batch_id"))).toList(),input.batchId());}
  if(Set.of("PRODUCTION_OUT","RAW_RETURN","SEMI_RETURN","PROCESS_RAW_RETURN").contains(input.type())&&step==null)throw new ServiceException("请选择生产工单、产品明细和工序");
  if(binding!=null&&Set.of("SEMI_IN","FINISHED_IN","RAW_PROCESS_IN").contains(input.type())){var policies=jdbc.queryForList("SELECT completion_policy FROM metal_process_batch WHERE batch_id=?",binding);if(!policies.isEmpty()&&BatchCompletionRules.POLICY.equals(policies.get(0).get("completion_policy")))BatchCompletionRules.requireOutput(jdbc.queryForObject("SELECT COUNT(DISTINCT "+BatchOutputQueries.actionKey("o")+") FROM metal_warehouse_order o WHERE batch_id=? AND status='POSTED' AND type IN ('SEMI_IN','FINISHED_IN','RAW_PROCESS_IN')",Long.class,binding));}
  Map<String,Object> recovery=ProcessRawReturnService.TYPE.equals(input.type())?new ProcessRawReturnService(jdbc,scope).context(input.factoryId(),input.workOrderId(),input.itemId(),input.processId(),binding):null;
  BigDecimal recoveryDraft=BigDecimal.ZERO,externalRawDraft=BigDecimal.ZERO;
  if(input.lines().isEmpty()||input.lines().size()>1000)throw new ServiceException("须导入1至1000条明细");List<Map<String,Object>> result=new ArrayList<>();int n=1;
  RawReturnAllowance.Snapshot allowance=Set.of("RAW_RETURN","SEMI_RETURN").contains(input.type())?RawReturnAllowance.load(jdbc,binding):null;BigDecimal importedRawReturn=BigDecimal.ZERO;
  var policy=new SemiSourcePolicyService(jdbc,scope);String importProfile=null;var skippedDraft=new HashMap<Long,Long>();long importedExternal=0;long importedOutput=0;Map<String,String> draftCustomers=new HashMap<>();
  Map<Long,BigDecimal> outgoingWeights=new HashMap<>(),releaseWeights=new HashMap<>();Map<Long,Long> outgoingPieces=new HashMap<>(),releasePieces=new HashMap<>();
  Map<Long,List<Integer>> releaseRows=new LinkedHashMap<>();Map<Long,Map<String,Object>> releaseBalances=new HashMap<>();
  Map<Long,BigDecimal> returnedWeights=new HashMap<>();Map<Long,Long> returnedQuantities=new HashMap<>();
  var inputStocks=new LinkedHashMap<Long,Map<String,Object>>();var returnSources=new LinkedHashMap<Long,Map<String,Object>>();
  boolean outgoing=input.type().endsWith("OUT"),returning=Set.of("RAW_RETURN","SEMI_RETURN","PRODUCT_RETURN").contains(input.type());
  for(int index=0;index<input.lines().size();index++){var line=input.lines().get(index);inspection.sheetRow = index + 2;
   if(outgoing&&line.inventoryId()!=null&&!inputStocks.containsKey(line.inventoryId())){var source=new LinkedHashMap<>(one("SELECT * FROM metal_inventory WHERE inventory_id=? AND del_flag='0'",line.inventoryId()));source.put("inventory_id",line.inventoryId());inputStocks.put(line.inventoryId(),source);}
   if(returning&&line.sourceLineId()!=null&&!returnSources.containsKey(line.sourceLineId())){var source=new LinkedHashMap<>(one("SELECT l.*,o.factory_id,o.status,o.type,o.batch_id FROM metal_warehouse_order_line l JOIN metal_warehouse_order o ON o.order_id=l.order_id WHERE l.line_id=?",line.sourceLineId()));source.put("line_id",line.sourceLineId());returnSources.put(line.sourceLineId(),source);}
  }
  inspection.sheetRow = 0;
  var measuredSources=new ArrayList<Map<String,Object>>(inputStocks.values());measuredSources.addAll(returnSources.values());InventoryMeasurement.enrich(jdbc,measuredSources);
  Map<String,Object> outputBatch=null;int outputVersion=0;String rawOutputMode="WEIGHT";
  if(binding!=null&&Set.of("SEMI_IN","FINISHED_IN","RAW_PROCESS_IN").contains(input.type())){outputBatch=new LinkedHashMap<>(step);outputBatch.putAll(one("SELECT * FROM metal_process_batch WHERE batch_id=?",binding));outputBatch.put("batch_id",binding);if("RAW_PROCESS_IN".equals(input.type())){String snapshot=jdbc.queryForObject("SELECT CAST(product_snapshot AS CHAR) FROM metal_work_order_item WHERE item_id=?",String.class,input.itemId());var saved=JSON.parseObject(Objects.toString(snapshot,"{}"));outputVersion=saved.getIntValue("measurementPolicyVersion");rawOutputMode=InventoryMeasurement.outputMode(jdbc,outputBatch,"RAW");}}
  for(Line line:input.lines()){n++;inspection.sheetRow = n;
   if(recovery!=null){ProcessRawReturnService.validateLine(line,(String)recovery.get("customer"));recoveryDraft=recoveryDraft.add(line.netWeight());ProcessRawReturnService.require(new BigDecimal(recovery.get("remainingWeight").toString()),recoveryDraft);}
   if(line.netWeight().signum()<0||(!"RAW_RETURN".equals(input.type())&&line.netWeight().signum()==0)||line.quantity()!=null&&(line.quantity()<0||line.quantity()>1000000))throw new ServiceException("RAW_RETURN".equals(input.type())?"净重不能小于0，数量须在合法范围内":"净重须大于0，数量须在合法范围内");
   if(line.grossWeight()!=null){BigDecimal impurity=line.impurity()==null?BigDecimal.ZERO:line.impurity();if(impurity.compareTo(line.grossWeight())>0||line.grossWeight().subtract(impurity).compareTo(line.netWeight())!=0)throw new ServiceException("净重须等于毛重减杂质");}
   boolean out=input.type().endsWith("OUT"),ret=Set.of("RAW_RETURN","SEMI_RETURN","PRODUCT_RETURN").contains(input.type());Map<String,Object> source;String category=line.category();Long reference=line.referenceId(),choice;String batch=line.batchNo();
   if(out){if(line.inventoryId()==null||line.sourceLineId()!=null)throw new ServiceException("出库须填写库存ID");source=inputStocks.get(line.inventoryId());if(!Objects.equals(id(source.get("factory_id")),input.factoryId()))throw new ServiceException("库存不属于本厂",403);if(!Objects.equals(id(source.get("warehouse_id")),input.warehouseId()))throw new ServiceException("库存不属于所选库房");WarehouseService.validateOwnership(source);BusinessDecimal.requireCompatibleBalance(new BigDecimal(source.get("net_weight").toString()),"库存#"+line.inventoryId());MaterialOwnership.inherit(line.materialOwnership(),source);if("PRODUCTION_OUT".equals(input.type())&&"RAW".equals(source.get("category")))MaterialOwnership.production(source,one("SELECT * FROM metal_work_order WHERE work_order_id=?",input.workOrderId()));if("RAW".equals(source.get("category"))){var recoveryGuard=new ProcessRawReturnService(jdbc,scope);if(input.type().equals("PRODUCTION_OUT"))recoveryGuard.guardProduction(line.inventoryId(),one("SELECT * FROM metal_work_order WHERE work_order_id=?",input.workOrderId()));else recoveryGuard.guardStock(line.inventoryId(),null,false,false);}category=source.get("category").toString();reference=id(source.get("reference_id"));batch=source.get("batch_no").toString();choice=line.inventoryId();
    if(input.type().equals("PRODUCTION_OUT")){ProcessingInputService.require(jdbc,source,step);if(ProcessingPolicy.v2(step)&&category.equals("RAW")&&!RawPlanService.internalInput(jdbc,line.inventoryId(),input.itemId())){externalRawDraft=externalRawDraft.add(line.netWeight());RawPlanService.requireCapacity(jdbc,input.itemId(),externalRawDraft,null);}}
    if(input.type().equals("PRODUCTION_OUT")&&category.equals("RAW")&&(line.releaseId()!=null||line.skipPermitId()!=null||line.skipPermitVersion()!=null))throw new ServiceException("原料领料不能关联半成品释放或工艺跳步许可");
    BigDecimal outWeight=outgoingWeights.merge(line.inventoryId(),line.netWeight(),BigDecimal::add);long outQty=outgoingPieces.merge(line.inventoryId(),line.quantity()==null?0:(line.quantity()==null?0:line.quantity()),Long::sum);var reservedStock=WarehouseReservations.stock(jdbc,line.inventoryId());WarehouseFlowRules.available(new BigDecimal(source.get("net_weight").toString()),id(source.get("quantity")),WarehouseReservations.d(reservedStock.get("weight")),WarehouseReservations.n(reservedStock.get("quantity")),outWeight,outQty,InventoryMeasurement.weight(source));
    if(input.type().equals("PRODUCTION_OUT")&&category.equals("SEMI")){var target=new HashMap<String,Object>(step);target.put("item_id",input.itemId());target.put("work_order_id",input.workOrderId());target.put("sequence_no",step.get("sequence_no"));semi.validateSource(source,target,line.releaseId(),line.skipPermitId(),line.skipPermitVersion());var origin=semi.sourceBatch(source);var trace=policy.decide(origin,target,line.skipPermitId(),line.skipPermitVersion());if (inspection.traces != null) { inspection.traces.put(n - 2, trace); } String profile=JSON.toJSONString(new java.util.TreeMap<>(Map.of("processed",trace.get("processed"),"skipped",trace.get("skipped"))));RouteExecutionRules.sameProfile(importProfile,profile);importProfile=profile;if(binding!=null)RouteExecutionRules.sameProfile(policy.existingProfile(binding,target,-1),profile);for(long seq:(List<Long>)trace.get("newSkipped")){long pending=skippedDraft.merge(seq,(line.quantity()==null?0:line.quantity()),Long::sum);long local=jdbc.queryForObject("SELECT COALESCE(SUM(CASE WHEN status='SETTLED' THEN completed_quantity ELSE planned_quantity END),0) FROM metal_process_batch WHERE item_id=? AND sequence_no=? AND status IN ('OPEN','SETTLED')",Long.class,input.itemId(),seq);long planned=jdbc.queryForObject("SELECT quantity FROM metal_work_order_item WHERE item_id=?",Long.class,input.itemId());RouteExecutionRules.capacity(planned,local,0,semi.credit(input.itemId(),seq),pending+importedExternal);}if(line.releaseId()!=null){if(!InventoryMeasurement.weight(source))importedExternal+=line.quantity()==null?0:line.quantity();if(!InventoryMeasurement.weight(source)&&importedExternal>semi.entryCapacity(input.itemId(),id(step.get("sequence_no"))))throw new ServiceException("导入外部半成品接入超过前置步骤可用件数");var available=releaseBalances.computeIfAbsent(line.releaseId(),semi::availableRelease);BusinessDecimal.requireCompatibleBalance(SemiFlowService.dec(available.get("available_weight")),"释放记录#"+line.releaseId());releaseRows.computeIfAbsent(line.releaseId(),key->new ArrayList<>()).add(n);long rq=releasePieces.merge(line.releaseId(),(line.quantity()==null?0:line.quantity()),Long::sum);BigDecimal rw=releaseWeights.merge(line.releaseId(),line.netWeight(),BigDecimal::add);if((!InventoryMeasurement.weight(source)&&rq>SemiFlowService.num(available.get("available_quantity")))||rw.compareTo(SemiFlowService.dec(available.get("available_weight")))>0)throw new ServiceException("导入合计超过已释放可领额度");}}else if(!input.type().equals("PRODUCTION_OUT"))semi.guardStock(line.inventoryId());

   }else if(ret){if(line.sourceLineId()==null||line.inventoryId()!=null)throw new ServiceException("还库须填写原出库明细ID");source=returnSources.get(line.sourceLineId());if(!Objects.equals(id(source.get("factory_id")),input.factoryId()))throw new ServiceException("来源出库不属于本厂",403);if(!"POSTED".equals(source.get("status")))throw new ServiceException("来源出库已冲销");if(input.type().equals("RAW_RETURN")&&(!"PRODUCTION_OUT".equals(source.get("type"))||binding==null||!binding.equals(id(source.get("batch_id")))))throw new ServiceException("原料还库须关联同批次生产领料");if(input.type().equals("PRODUCT_RETURN")&&!"PRODUCT_OUT".equals(source.get("type")))throw new ServiceException("成品退还须关联产品出库");if(input.type().equals("SEMI_RETURN")&&(!"PRODUCTION_OUT".equals(source.get("type"))||binding==null||!binding.equals(id(source.get("batch_id")))))throw new ServiceException("半成品还库须关联同批次生产领料");category=source.get("category").toString();reference=id(source.get("reference_id"));batch=source.get("batch_no").toString();choice=line.sourceLineId();if(category.equals("RAW")||input.type().equals("SEMI_RETURN")){var original=one("SELECT warehouse_id FROM metal_inventory WHERE inventory_id=?",source.get("inventory_id"));if(!input.warehouseId().equals(id(original.get("warehouse_id"))))throw new ServiceException("原料还库须退回原出库库存所在仓库");}
    var sums=one("SELECT COALESCE(SUM(l.net_weight),0) weight,COALESCE(SUM(l.quantity),0) quantity FROM metal_warehouse_order_line l JOIN metal_warehouse_order o ON o.order_id=l.order_id WHERE l.source_line_id=? AND o.status='POSTED'",choice);BigDecimal weight=returnedWeights.merge(choice,line.netWeight(),BigDecimal::add);long qty=returnedQuantities.merge(choice,line.quantity()==null?0:(line.quantity()==null?0:line.quantity()),Long::sum);if(new BigDecimal(sums.get("weight").toString()).add(weight).compareTo(new BigDecimal(source.get("net_weight").toString()))>0||(!InventoryMeasurement.weight(source)&&id(sums.get("quantity"))+qty>id(source.get("quantity"))))throw new ServiceException("累计退还超过原出库净重或数量");if(input.type().equals("SEMI_RETURN")&&!InventoryMeasurement.weight(source))SemiFlowRules.release(id(source.get("quantity"))-id(sums.get("quantity")),new BigDecimal(source.get("net_weight").toString()).subtract(new BigDecimal(sums.get("weight").toString())),qty,weight);if(allowance!=null){RawReturnAllowance.require(new BigDecimal(source.get("net_weight").toString()).subtract(new BigDecimal(sums.get("weight").toString())).subtract(weight.subtract(line.netWeight())),allowance.remaining().subtract(importedRawReturn),line.netWeight(),allowance.status());importedRawReturn=importedRawReturn.add(line.netWeight());if("SEMI_RETURN".equals(input.type())){long returns=returnedQuantities.values().stream().mapToLong(Long::longValue).sum();long output=jdbc.queryForObject("SELECT COALESCE(SUM(l.quantity),0) FROM metal_warehouse_order o JOIN metal_warehouse_order_line l ON l.order_id=o.order_id WHERE o.batch_id=? AND o.status='POSTED' AND o.type IN ('SEMI_IN','FINISHED_IN','RAW_PROCESS_IN')",Long.class,binding);if(output>0&&!WeightStageProgressService.hasWeightInput(jdbc,binding)&&!SemiMeasurementRules.weight(one("SELECT * FROM metal_process_batch WHERE batch_id=?",binding)))WarehouseService.validateDownstreamQuantity(2,WarehouseService.eligibleSemiQuantity(jdbc,one("SELECT * FROM metal_process_batch WHERE batch_id=?",binding))-returns,output);}}
   }else{if(line.inventoryId()!=null||line.sourceLineId()!=null||reference==null)throw new ServiceException("入库须填写资料ID");choice=reference;if("RAW".equals(category))source=one("SELECT m.material_id id,m.material_code code,m.material_name name,m.material_type,m.metal_type_id,t.name metal_type_name,m.specification FROM metal_material m JOIN metal_type t ON t.metal_type_id=m.metal_type_id WHERE m.material_id=? AND m.del_flag='0'",reference);else source=one("SELECT product_code code,product_name name,specification FROM metal_product WHERE product_id=? AND del_flag='0'",reference);}
   scope.requireCatalog("RAW".equals(category)?"material":"product",reference,input.factoryId());
   Map<String,Object> material="RAW".equals(category)?(out||ret?one("SELECT material_type,metal_type_id,(SELECT name FROM metal_type WHERE metal_type_id=m.metal_type_id) metal_type_name FROM metal_material m WHERE material_id=? AND del_flag='0'",reference):source):null;
   if(material!=null&&Set.of("PRODUCTION_OUT","PROCESS_RAW_RETURN","RAW_PROCESS_IN").contains(input.type())){if(step!=null&&ProcessingPolicy.v2(step)){if(id(material.get("metal_type_id"))!=ProcessingPolicy.metalId(JSON.parseObject(step.get("product_snapshot").toString())))throw new ServiceException("原料与工单金属不一致");}else MaterialTypes.requireProduction(id(material.get("metal_type_id")));}
   if("RAW_IN".equals(input.type()))ProcessingOutputOrigin.determine(jdbc,input.type(),category,line,material,null,null);
   String expected=switch(input.type()){case "RAW_IN","RAW_RETURN","EXCHANGE_OUT","PROCESS_RAW_RETURN","RAW_PROCESS_IN"->"RAW";case "FINISHED_IN","PRODUCT_OUT","PRODUCT_RETURN"->"FINISHED";case "SEMI_IN","SEMI_OUT","SEMI_RETURN"->"SEMI";default->null;};if(expected!=null&&!expected.equals(category)||input.type().equals("PRODUCTION_OUT")&&!Set.of("RAW","SEMI").contains(category))throw new ServiceException("物料分类与单据类型不匹配");String effectiveMode=out||ret?InventoryMeasurement.mode(source):"RAW".equals(category)?("RAW_PROCESS_IN".equals(input.type())?rawOutputMode:"WEIGHT"):SemiMeasurementRules.mode(step==null?null:step.get("measurement_mode"));int measurementVersion=out||ret?((Number)source.getOrDefault("measurement_policy_version",0)).intValue():"RAW_PROCESS_IN".equals(input.type())?outputVersion:0;boolean weightManaged="WEIGHT".equals(effectiveMode);boolean referenceAllowed=weightManaged&&(category.equals("SEMI")||category.equals("RAW")&&measurementVersion>=3);SemiMeasurementRules.reference(line.referenceQuantity());if(weightManaged&&line.quantity()!=null&&line.quantity()!=0)throw new ServiceException("重量型物料数量为0，请使用可用的参考件数列");if(!referenceAllowed&&line.referenceQuantity()!=null)throw new ServiceException("当前物料不接受参考件数");long quantity=weightManaged?0:line.quantity()==null?0:line.quantity();if(!weightManaged&&quantity<1)throw new ServiceException("按件物料数量须为正整数");if(!weightManaged&&line.netWeight().signum()<=0)throw new ServiceException("按件物料实测净重须大于0");
   if(step!=null&&input.type().endsWith("IN")){if(!"RAW_PROCESS_IN".equals(input.type())&&!reference.equals(id(step.get("product_id"))))throw new ServiceException("产出产品必须属于所选产品明细");if(batch!=null&&!batch.isBlank())throw new ServiceException("生产产出批次号必须留空");long last=jdbc.queryForObject("SELECT MAX(sequence_no) FROM metal_work_order_step WHERE item_id=?",Long.class,input.itemId());ProcessingPolicy.requireOutput(input.type(),step,id(step.get("sequence_no")),last);if(binding==null)throw new ServiceException("请先生产领料");if(!MeasurementPolicy.configurable(jdbc,step)&&(!ProcessingPolicy.v2(step)||"POST_PROCESS".equals(step.get("process_role"))))SemiMeasurementRules.requireIntermediateInput(ProcessingPolicy.v2(step)?Math.max(2,id(step.get("sequence_no"))):id(step.get("sequence_no")),WeightStageProgressService.semiInput(jdbc,binding));importedOutput+=quantity;Long registered=jdbc.queryForObject("SELECT COALESCE(SUM(l.quantity),0) FROM metal_warehouse_order o JOIN metal_warehouse_order_line l ON l.order_id=o.order_id WHERE o.batch_id=? AND o.status='POSTED' AND o.type IN ('SEMI_IN','FINISHED_IN','RAW_PROCESS_IN')",Long.class,binding);long existing=registered==null?0:registered;if(!weightManaged)WarehouseService.validateOutputQuantity(id(outputBatch.get("planned_quantity")),existing,importedOutput);WarehouseService.validateDownstreamOutput(jdbc,outputBatch,existing+importedOutput);}

   if(!out&&!ret&&step==null&&!"RAW".equals(category)&&batch!=null&&!batch.isBlank()){
    String customer=WarehouseService.normalizeOrganization(line.organization()),key=category+":"+reference+":"+batch;
    if(draftCustomers.containsKey(key))WarehouseService.validateCustomerIdentity(category,draftCustomers.get(key),customer);
    draftCustomers.put(key,customer);
    for(var existing:jdbc.queryForList("SELECT organization,origin_batch_id FROM metal_inventory WHERE factory_id=? AND warehouse_id=? AND category=? AND reference_id=? AND batch_no=?",input.factoryId(),input.warehouseId(),category,reference,batch))WarehouseService.validateProductStockIdentity(category,(String)existing.get("organization"),customer,id(existing.get("origin_batch_id")),null);
   }
   Map<String,Object> customer=null;Long customerId=null;
   if("RAW".equals(category)){if("RAW_IN".equals(input.type())){customer=new RawInventoryCustomers(jdbc).selected(input.factoryId(),line,false);customerId=line.customerId();}else if(out||ret){customerId=id(source.get("customer_id"));RawInventoryCustomers.inherited(line,customerId);}}else if(line.customerId()!=null||line.customerVersion()!=null)throw new ServiceException("仅原材料入库可选择客户档案");
   if("RAW_IN".equals(input.type())&&batch!=null&&!batch.isBlank())for(var existing:jdbc.queryForList("SELECT inventory_id FROM metal_inventory WHERE factory_id=? AND warehouse_id=? AND category='RAW' AND reference_id=? AND batch_no=? AND raw_customer_key=? AND raw_kind_key=?",input.factoryId(),input.warehouseId(),reference,batch,MaterialOwnership.rawKey(customer.get("material_ownership").toString(),input.factoryId(),customerId,customer.get("company_name").toString()),RawMaterialKinds.initial(material.get("material_type"))))new ProcessRawReturnService(jdbc,scope).guardAppend(id(existing.get("inventory_id")));
   var row=new LinkedHashMap<String,Object>();row.put("powderOrigin",line.powderOrigin());row.put("materialOwnership",customer!=null?customer.get("material_ownership"):source.get("material_ownership"));row.put("customerId",customerId==null?null:customerId.toString());row.put("customerVersion",customer==null?null:line.customerVersion());row.put("skipPermitId",line.skipPermitId()==null?null:line.skipPermitId().toString());row.put("skipPermitVersion",line.skipPermitVersion());row.put("releaseId",line.releaseId()==null?null:line.releaseId().toString());row.put("grossWeight",line.grossWeight()==null?null:line.grossWeight().toPlainString());row.put("impurity",line.impurity()==null?null:line.impurity().toPlainString());row.put("purity",line.purity()==null?null:line.purity().toPlainString());row.put("organization",customer!=null?customer.get("company_name"):recovery!=null?recovery.get("customer"):WarehouseService.normalizeOrganization(out||ret?(String)source.get("organization"):line.organization()));row.put("receivingOrganization",line.receivingOrganization());row.put("purpose",line.purpose());row.put("remark",line.remark());row.put("choiceId",choice.toString()+(line.releaseId()==null?"":":"+line.releaseId()));row.put("category",category);row.put("referenceId",reference.toString());row.put("inventoryId",line.inventoryId()==null?null:line.inventoryId().toString());row.put("sourceLineId",line.sourceLineId()==null?null:line.sourceLineId().toString());row.put("netWeight",line.netWeight().toPlainString());row.put("measurementMode",effectiveMode);row.put("effectiveMeasurementMode",effectiveMode);row.put("measurementPolicyVersion",measurementVersion);row.put("referenceQuantity",line.referenceQuantity());row.put("quantity",weightManaged&&!"RAW".equals(category)?null:quantity);row.put("batchNo",batch);row.put("code",source.get("code"));row.put("name",source.get("name"));row.put("specification",source.get("specification"));row.put("unit",weightManaged?"g":"件");if(material!=null){row.put("materialType",material.get("material_type"));row.put("metalTypeId",String.valueOf(material.get("metal_type_id")));row.put("metalTypeName",material.get("metal_type_name"));}result.add(row);
  }
  inspection.sheetRow = 0;
  if("PRODUCTION_OUT".equals(input.type())){var target=new LinkedHashMap<>(step);target.put("batch_id",binding);ProcessingInputService.requireBatchModes(jdbc,target,new ArrayList<>(inputStocks.values()),null);}
  if(binding!=null&&Set.of("SEMI_IN","FINISHED_IN","RAW_PROCESS_IN").contains(input.type())){var mass=RawReturnAllowance.load(jdbc,binding);if(!"OPEN".equals(mass.status()))throw new ServiceException("批次已结束，不能导入产出");SemiMeasurementRules.requireWeight(mass.remaining(),input.lines().stream().map(Line::netWeight).reduce(BigDecimal.ZERO,BigDecimal::add));}
  if(binding!=null&&"SEMI_RETURN".equals(input.type())){BigDecimal returned=input.lines().stream().map(Line::netWeight).reduce(BigDecimal.ZERO,BigDecimal::add);long outputs=jdbc.queryForObject("SELECT COUNT(DISTINCT "+BatchOutputQueries.actionKey("o")+") FROM metal_warehouse_order o WHERE batch_id=? AND status='POSTED' AND type IN ('SEMI_IN','FINISHED_IN','RAW_PROCESS_IN')",Long.class,binding);if(outputs>0)SemiMeasurementRules.requireIntermediateInput(id(step.get("sequence_no")),WeightStageProgressService.semiInput(jdbc,binding).subtract(returned));}
  for (var entry : releaseRows.entrySet()) {
   long releaseId = entry.getKey();
   var available = releaseBalances.get(releaseId);
   BigDecimal weight = SemiFlowService.dec(available.get("available_weight"));
   long pieces = SemiFlowService.num(available.get("available_quantity"));
   String error = SemiMeasurementRules.weight(available)
       ? SemiMeasurementRules.weightError(weight, releaseWeights.get(releaseId))
       : SemiFlowRules.releaseError(pieces, weight, releasePieces.get(releaseId), releaseWeights.get(releaseId));
   if (error != null) {
    inspection.relatedRows = entry.getValue();
    throw new ServiceException("释放记录" + releaseId
        + "：全部件数与全部净重须同时领完；可用" + available.get("available_quantity") + "件 / "
        + weight.setScale(6).toPlainString() + "g。" + error);
   }
  }
  return result;
 }
}
