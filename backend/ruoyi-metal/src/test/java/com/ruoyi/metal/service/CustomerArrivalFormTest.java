package com.ruoyi.metal.service;

import org.junit.jupiter.api.Test;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import com.ruoyi.metal.security.FactoryScope;
import static org.mockito.Mockito.*;
import com.ruoyi.common.exception.ServiceException;
import static org.junit.jupiter.api.Assertions.*;

class CustomerArrivalFormTest {
 @Test void customerArrivalAcceptsPowderUntreatedAndMetal(){
  for(String form:new String[]{"POWDER","UNTREATED","METAL"})assertDoesNotThrow(()->StorageLedgerService.requireCustomerArrivalForm("CUSTOMER_IN",form,"M001"));
  for(Object form:new Object[]{"",null,"UNKNOWN"}){
   var error=assertThrows(ServiceException.class,()->StorageLedgerService.requireCustomerArrivalForm("CUSTOMER_IN",form,"M-BAD"));
   assertTrue(error.getMessage().contains("M-BAD"));assertTrue(error.getMessage().contains("本厂有效物料"));
  }
 }
 @Test void otherInboundTypesRetainTheirMetalRules(){
  for(String type:new String[]{"RAW_IN","PROCESS_RAW_IN","RECOVERY_RETURN"})assertDoesNotThrow(()->StorageLedgerService.requireCustomerArrivalForm(type,"METAL","M-METAL"));
 }
 @Test void normalizationUsesCatalogFormAndAllowsCustomerMetal(){
  var jdbc=mock(JdbcTemplate.class);
  when(jdbc.queryForList(contains("FROM metal_warehouse"),any(Object[].class))).thenReturn(List.of(Map.of("warehouse_id",1L)));
  when(jdbc.queryForList(contains("FROM metal_material"),any(Object[].class))).thenReturn(List.of(Map.of("material_id",2L,"material_code","M-METAL","material_form","METAL","measurement_mode","WEIGHT","material_name","金属料","metal_type_id",3L,"metal_name","铱")));
  var ledger=new StorageLedgerService(jdbc,mock(FactoryScope.class),mock(StorageReservationService.class));
  var forged=new HashMap<String,Object>(Map.of("warehouseId","1","materialId","2","category","RAW","form","POWDER","productionIdentity",Map.of("form","POWDER")));
  forged.remove("productionIdentity");
  var customer=ledger.normalizeInbound(8L,"CUSTOMER_IN",new HashMap<>(forged));
  assertEquals("METAL",((Map<?,?>)customer.get("identity")).get("form"));
  var result=ledger.normalizeInbound(8L,"PROCESS_RAW_IN",forged);
  assertEquals("METAL",((Map<?,?>)result.get("identity")).get("form"));
 }

}
