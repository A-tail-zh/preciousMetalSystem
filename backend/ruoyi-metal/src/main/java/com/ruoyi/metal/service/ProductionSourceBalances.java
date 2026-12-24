package com.ruoyi.metal.service;

import com.ruoyi.common.exception.ServiceException;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import static com.ruoyi.metal.service.ProductionExecutionService.amount;
import static com.ruoyi.metal.service.ProductionExecutionService.number;

/** Replays derived production sources only; physical stock, ownership and debts are never changed here. */
final class ProductionSourceBalances {
 private final JdbcTemplate jdbc;
 ProductionSourceBalances(JdbcTemplate jdbc){this.jdbc=jdbc;}
 private List<Map<String,Object>> rows(String sql,Object...args){return jdbc.queryForList(ProductionBatchMaterialService.currentRead(sql),args);}
 private <T> List<T> rows(String sql,Class<T> type,Object...args){return jdbc.queryForList(ProductionBatchMaterialService.currentRead(sql),type,args);}
 void requireAcyclicInput(long factory,long target,long stock){
  var checked=new HashSet<Long>();var visiting=new HashSet<Long>();
  for(long source:rows("SELECT DISTINCT execution_id FROM metal_production_execution_event WHERE factory_id=? AND stock_id=? AND event_type='OUTPUT' AND reversed=0 FOR UPDATE",Long.class,factory,stock))checkInputPath(factory,target,source,visiting,checked);
 }
 private void checkInputPath(long factory,long target,long source,Set<Long> visiting,Set<Long> checked){
  if(source==target)throw new ServiceException("加工来源形成循环：所选物料不能领入批次"+target+"，请改用新批次领料",409);
  if(checked.contains(source))return;
  if(!visiting.add(source))throw new ServiceException("加工来源形成循环，请先核对来源批次的领料与产出记录",409);
  for(long parent:rows("SELECT DISTINCT COALESCE(src.execution_id,ev.source_execution_id) FROM metal_production_execution_event ev LEFT JOIN metal_production_execution_event src ON src.factory_id=ev.factory_id AND src.stock_id=ev.stock_id AND src.event_type='OUTPUT' AND src.reversed=0 WHERE ev.factory_id=? AND ev.execution_id=? AND ev.event_type='INPUT' AND ev.reversed=0 AND COALESCE(src.execution_id,ev.source_execution_id) IS NOT NULL FOR UPDATE",Long.class,factory,source))checkInputPath(factory,target,parent,visiting,checked);
  visiting.remove(source);checked.add(source);
 }
 static List<BigDecimal> take(List<BigDecimal> pool,BigDecimal weight){
  BigDecimal total=pool.get(0).add(pool.get(1));
  if(weight.signum()<0||weight.compareTo(total)>0)throw new ServiceException("来源分配超过剩余实际份额",409);
  if(weight.signum()==0)return List.of(amount(null),amount(null));
  var shares=ProductionExecutionService.allocateLoss(weight,pool.get(0),pool.get(1));
  for(int i=0;i<2;i++)pool.set(i,pool.get(i).subtract(shares.get(i)));
  return shares;
 }
 List<BigDecimal> net(long execution){return new ProductionBatchMaterialService(jdbc).initialExecutionComposition(execution);}
 List<BigDecimal> remaining(long execution){var material=new ProductionBatchMaterialService(jdbc);material.initialExecutionComposition(execution);var r=material.remaining(execution);return List.of(amount(r.get("customerWeight")),amount(r.get("factoryWeight")));}
 List<BigDecimal> loss(long execution, BigDecimal expected) {
  var remaining = new ArrayList<>(net(execution));
  var events = rows("SELECT id,weight,customer_weight,factory_weight FROM metal_production_execution_event WHERE execution_id=? AND reversed=0 AND event_type IN ('OUTPUT','RECOVERY') ORDER BY id FOR UPDATE", execution);
  for (var event : events) {
   if (event.get("customer_weight") == null || event.get("factory_weight") == null || event.get("weight") == null) {
    throw new ServiceException("产出缺少已确认来源重量", 409);
   }
   var shares = List.of(amount(event.get("customer_weight")), amount(event.get("factory_weight")));
   if (shares.stream().anyMatch(w -> w.signum() < 0) || shares.get(0).add(shares.get(1)).compareTo(amount(event.get("weight"))) != 0) {
    throw new ServiceException("已确认产出来源快照与实物不一致", 409);
   }
   for (int i = 0; i < shares.size(); i++) {
    if (shares.get(i).compareTo(remaining.get(i)) > 0) {
     throw new ServiceException("退料或产出超过当前剩余来源份额，不能改写已确认产出来源", 409);
    }
    remaining.set(i, remaining.get(i).subtract(shares.get(i)));
   }
  }
  if (remaining.get(0).add(remaining.get(1)).compareTo(expected) != 0) {
   throw new ServiceException("来源损耗与实际加工损耗不一致", 409);
  }
  return remaining;
 }
}
