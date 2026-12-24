package com.ruoyi.metal.service;

import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import com.ruoyi.metal.catalog.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class ProductMeasurementPolicyTest {
 private ProductRecord product(List<String> types){
  var p=new ProductRecord();p.setFactoryId(7L);p.setMetalTypeId(1L);p.setProductType("平底坩埚");p.setCalculationVersion(2);p.setDimensions(ProductGeometryTest.FLAT);
  var steps=new ArrayList<ProductStep>();for(int i=0;i<types.size();i++){var step=new ProductStep();step.setProcessId((long)i+1);step.setProcessName("任意工序名称"+i);step.setLoss(BigDecimal.ONE);step.setMeasurementMode(i==types.size()-1?"PIECE":i==0?"PIECE":"WEIGHT");steps.add(step);}p.setProcesses(steps);return p;
 }
 private ProductService service(List<String> types){
  var jdbc=mock(JdbcTemplate.class);var rules=mock(QuoteRuleService.class);
  when(rules.metalName(1L)).thenReturn("铱");when(rules.volumeRuleForMetal(any())).thenReturn(Map.of("piValue","3.14","curvedBottomFactor","1.03"));when(rules.rule(1L)).thenReturn(Map.of("density","22.65"));
  when(jdbc.queryForList(startsWith("SELECT process_id"),any(Object[].class))).thenReturn(List.of(Map.of("process_id",1L)));
  var rows=new ArrayList<Map<String,Object>>();for(int i=0;i<types.size();i++)rows.add(Map.of("process_id",(long)i+1,"type_name",types.get(i)));
  when(jdbc.queryForList(startsWith("SELECT p.process_id,COALESCE(t.type_name,p.process_name)"),any(Object[].class))).thenReturn(rows);
  return new ProductService(null,FactoryCatalogTestFixtures.scope(),FactoryCatalogTestFixtures.productTypes(jdbc),rules,mock(StorageConfigurationService.class));
 }
 @Test void preparationAndIntermediateModesAreSavedWithoutStageNormalization(){
  var types=List.of("酸洗","熔锭","焊接");var p=product(types);service(types).prepare(p,null);
  assertEquals(List.of("PIECE","WEIGHT","PIECE"),p.getProcesses().stream().map(ProductStep::getMeasurementMode).toList());
 }
 @Test void postOnlyIsPieceAndFinalMeltingIsPiece(){
  for(var types:List.of(List.of("焊接","打磨"),List.of("熔锭"))){var p=product(types);service(types).prepare(p,null);assertTrue(p.getProcesses().stream().allMatch(s->"PIECE".equals(s.getMeasurementMode())));}
 }
 @Test void invalidStageOrderCannotBeSaved(){var types=List.of("熔锭","碎料","焊接");assertThrows(RuntimeException.class,()->service(types).prepare(product(types),null));}
 @Test void selectablePostProcessingModeIsNotReplacedWithPiece(){
  var types=List.of("焊接","打磨");var p=product(types);p.getProcesses().get(0).setMeasurementMode("WEIGHT");service(types).prepare(p,null);
  assertEquals(List.of("WEIGHT","PIECE"),p.getProcesses().stream().map(ProductStep::getMeasurementMode).toList());
 }
 @Test void finalWeightModeIsSavedAndInvalidEnumsAreRejected(){
  var types=List.of("焊接","打磨");var finalWeight=product(types);finalWeight.getProcesses().get(1).setMeasurementMode("WEIGHT");
  service(types).prepare(finalWeight,null);
  assertEquals("WEIGHT",finalWeight.getProcesses().get(1).getMeasurementMode());
  for(String mode:List.of("COUNT","weight",""," PIECE ")){var p=product(types);p.getProcesses().get(0).setMeasurementMode(mode);assertThrows(com.ruoyi.common.exception.ServiceException.class,()->service(types).prepare(p,null),mode);}
 }
 @Test void editingProductModesDoesNotMutateThePreviousRecord(){
  var types=List.of("酸洗","熔锭","焊接");var old=product(types);old.setId(42L);old.setCategory("铱平底坩埚");
  var current=product(types);current.getProcesses().get(0).setMeasurementMode("WEIGHT");service(types).prepare(current,old);
  assertEquals(List.of("PIECE","WEIGHT","PIECE"),old.getProcesses().stream().map(ProductStep::getMeasurementMode).toList());
  assertEquals(List.of("WEIGHT","WEIGHT","PIECE"),current.getProcesses().stream().map(ProductStep::getMeasurementMode).toList());
 }
 @Test void duplicateProcessesAndInvalidLossStayRejected(){
  var types=List.of("焊接","打磨");var duplicate=product(types);duplicate.getProcesses().get(1).setProcessId(1L);assertThrows(RuntimeException.class,()->service(types).prepare(duplicate,null));
  var loss=product(types);loss.getProcesses().get(0).setLoss(new BigDecimal("100.01"));assertThrows(RuntimeException.class,()->service(types).prepare(loss,null));
 }
 @Test void contractPercentageRetainsSixDecimals(){
  var types=List.of("焊接","打磨");
  var form=product(types);
  var rate=new BigDecimal("6.123456");
  form.getProcesses().get(0).setLoss(rate);
  service(types).prepare(form,null);
  assertEquals(rate,form.getProcesses().get(0).getLoss());
 }
 @Test void retiredPieceLossUnitIsRejected(){
  var types=List.of("焊接","打磨");var old=product(types);old.setCategory("铱平底坩埚");old.getProcesses().get(0).setLossUnit("G_PER_PIECE");old.getProcesses().get(0).setLoss(new BigDecimal("0.123456"));
  var changed=product(types);changed.getProcesses().get(0).setLossUnit("G_PER_PIECE");
  var error=assertThrows(com.ruoyi.common.exception.ServiceException.class,()->service(types).prepare(changed,old));assertEquals("合同约定加工损耗单位无效",error.getMessage());
 }
}
