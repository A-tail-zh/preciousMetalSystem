package com.ruoyi.metal.service;

import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import org.springframework.jdbc.core.JdbcTemplate;
import com.alibaba.fastjson2.JSON;

class ProductionSourceBalancesTest {
 @Test void multipleOutputsDeductTheirExactSharesFromConfirmedSources() {
  var jdbc=mock(JdbcTemplate.class);
  when(jdbc.queryForList(startsWith("SELECT * FROM metal_production_material_source WHERE execution_id"),eq(1L)))
      .thenReturn(List.of(Map.of("id",2L,"source_kind","CUSTOMER","initial_weight","1"),Map.of("id",3L,"source_kind","FACTORY","initial_weight","2")));
  when(jdbc.queryForList(startsWith("SELECT id,weight,customer_weight"),eq(1L))).thenReturn(List.of(
      Map.of("weight","1","customer_weight","0.33","factory_weight","0.67"),
      Map.of("weight","1","customer_weight","0.34","factory_weight","0.66")));
  assertEquals(pool("0.33","0.67"),new ProductionSourceBalances(jdbc).loss(1,new BigDecimal("1")));
 }
 private static List<BigDecimal> pool(String customer,String factory){return new ArrayList<>(List.of(new BigDecimal(customer),new BigDecimal(factory)));}
 @Test void partialOutputsKeepRemaindersUntilTheLastBatch(){
  var balance=pool("1.00","2.00");
  assertEquals(pool("0.33","0.67"),ProductionSourceBalances.take(balance,new BigDecimal("1.00")));
  assertEquals(pool("0.34","0.66"),ProductionSourceBalances.take(balance,new BigDecimal("1.00")));
  assertEquals(pool("0.33","0.67"),ProductionSourceBalances.take(balance,new BigDecimal("1.00")));
  assertEquals(pool("0.00","0.00"),balance);
 }
 @Test void centTieIsNotRepeatedForEachPartialIssueOrLoss(){
  var balance=pool("0.01","0.01");
  assertEquals(pool("0.01","0.00"),ProductionSourceBalances.take(balance,new BigDecimal("0.01")));
  assertEquals(pool("0.00","0.01"),ProductionSourceBalances.take(balance,new BigDecimal("0.01")));
  assertEquals(pool("0.00","0.00"),balance);
  assertEquals(pool("0.00","0.00"),ProductionSourceBalances.take(balance,new BigDecimal("0.00")));
  assertThrows(com.ruoyi.common.exception.ServiceException.class,()->ProductionSourceBalances.take(balance,new BigDecimal("0.01")));
 }
 @Test void partialReceiptLeavesItsHandoverLossOutOfTheNextPool(){
  var stock=pool("1.00","2.00");var sent=new ArrayList<>(ProductionSourceBalances.take(stock,new BigDecimal("1.00")));
  var received=ProductionSourceBalances.take(sent,new BigDecimal("0.99"));
  assertEquals(new BigDecimal("0.99"),received.get(0).add(received.get(1)));
  assertEquals(new BigDecimal("0.01"),sent.get(0).add(sent.get(1)));
  assertEquals(new BigDecimal("2.00"),stock.get(0).add(stock.get(1)));
 }
}
