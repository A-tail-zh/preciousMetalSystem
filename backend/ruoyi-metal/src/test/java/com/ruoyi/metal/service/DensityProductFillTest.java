package com.ruoyi.metal.service;

import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.metal.security.FactoryScope;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DensityProductFillTest {
 @Test void changingDensityOnlyUpdatesTheRuleAndDoesNotRewriteProductWeights(){
  var jdbc=mock(JdbcTemplate.class);
  when(jdbc.queryForList(contains("SELECT version,density"),eq(9L))).thenReturn(List.of(Map.of("density",BigDecimal.ONE,"version",2,"del_flag","0")));
  try(var security=mockStatic(SecurityUtils.class)){
   security.when(SecurityUtils::getUsername).thenReturn("tester");
   MaterialService.saveDensity(jdbc,9L,7L,new BigDecimal("22.65"),2);
   verify(jdbc).update(startsWith("UPDATE metal_type_quote_rule SET density="),eq(new BigDecimal("22.65")),eq("tester"),eq(9L));
   verify(jdbc,never()).update(contains("metal_product"),any(Object[].class));
  }
 }
 @Test void overflowingDensityIsRejectedBeforeAnyWrite(){
  var jdbc=mock(JdbcTemplate.class);
  assertThrows(ServiceException.class,()->MaterialService.saveDensity(jdbc,9L,7L,new BigDecimal("999999999999999"),0));
  verifyNoInteractions(jdbc);
 }
 @Test void productionCandidatesExcludeFinishedButOtherUsesKeepThem(){
  var jdbc=mock(JdbcTemplate.class);var scope=mock(FactoryScope.class);var ledger=mock(StorageLedgerService.class);
  when(scope.isAdmin()).thenReturn(true);when(scope.resolveFactory(7L)).thenReturn(7L);
  when(ledger.options(eq(7L),anyMap())).thenReturn(List.of(Map.of("id","1","category","RAW"),Map.of("id","2","category","SEMI"),Map.of("id","3","category","PRODUCT")));
  var service=new StorageOrderService(jdbc,scope,ledger,mock(ProductionExecutionService.class));
  assertEquals(2,((List<?>)service.options(7L,null,"PRODUCTION_OUT").get("stocks")).size());assertEquals(3,((List<?>)service.options(7L,null,"PRODUCT_OUT").get("stocks")).size());
  when(scope.resolveFactory(8L)).thenThrow(new ServiceException("禁止跨厂",403));assertThrows(ServiceException.class,()->service.options(8L,null,"PRODUCTION_OUT"));verify(ledger,never()).options(eq(8L),anyMap());
 }
}
