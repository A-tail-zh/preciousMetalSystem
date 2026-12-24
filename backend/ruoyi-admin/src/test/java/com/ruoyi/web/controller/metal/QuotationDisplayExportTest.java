package com.ruoyi.web.controller.metal;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.Map;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import com.ruoyi.metal.service.DashboardService;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class QuotationDisplayExportTest {
 @Test void previewAcceptsManualNetWeightForShapeAwaitingFormula()throws Exception{
  var scope=mock(com.ruoyi.metal.security.FactoryScope.class);
  when(scope.resolveFactory(7L)).thenReturn(7L);
  var rules=new com.ruoyi.metal.service.QuoteRuleService(null,scope){
   @Override public String metalName(Long id){return "金";}
   @Override public Map<String,Object> rule(Long id){return Map.of("shortagePrice","4");}
   @Override public Map<String,Object> volumeRuleForMetal(Long id){return Map.of();}
  };
  var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(new QuoteController(rules,null)).build();
  var body=new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(Map.of("metalTypeId",1,"productType","销子","dimensions",Map.of("diameter","2","length","3"),"processingType","SHORTAGE_CUSTOM","quantity",10,"weight","100","lossRate","5","feeUnit","WEIGHT","processingPrice","4","advanceWeight","120"));
  var response=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/metal/quotation/calculate?factoryId=7")
          .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
  assertEquals(200,response.getStatus());
  var data=new com.fasterxml.jackson.databind.ObjectMapper().readTree(response.getContentAsByteArray()).get("data");
  assertEquals("100.00",data.get("unitWeight").asText());assertEquals("50.00",data.get("lossWeight").asText());
  assertEquals("4000.00",data.get("totalPrice").asText());
 }
 @Test void exportsQuotedLossRateAlongsideCalculatedGramsAndWeight()throws Exception{
  var item=Map.of("category","铱销子","processingTypeName","欠料定制","quantity",10,"dimensionFields",List.of(),"dimensions",Map.of(),"lossRate","5","lossWeight","50.00","unitWeight","100.00","totalWeight","1000.00");
  var quote=Map.<String,Object>of("quoteNo","QT-NEW","factoryName","测试厂","totalPrice","4200.00","items",List.of(item));
  var png=new java.io.ByteArrayOutputStream();
  javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(2,2,java.awt.image.BufferedImage.TYPE_INT_RGB),"png",png);
  try(var book=new XSSFWorkbook()){
   com.ruoyi.metal.service.QuotationWorkbook.write(book,quote,i->png.toByteArray());
   var text=new StringBuilder();for(var row:book.getSheetAt(0))for(var cell:row)text.append(cell.getStringCellValue()).append('\n');
   for(String label:List.of("理论损耗率（%）：5","理论损耗重量（g）：50.00","单件理论重量（g）：100.00","成品总净重（g）：1000.00"))
    assertTrue(text.toString().contains(label),label);
  }
 }
 @Test void downloadUsesFrozenDimensionAndTotalsAndOmitsPricingInputs()throws Exception{
  var service=mock(DashboardService.class);
  when(service.quotation(1L,7L)).thenReturn(Map.of("snapshotVersion",2,"quoteNo","QT-OLD","factoryName","历史厂","createTime","2026-11-04","totalPrice","42.00","items",List.of(Map.of("category","铱杆","dimensionFields", List.of(Map.of("key","diameter","label","直径","unit","cm")), "processingTypeName","来料定制","lossAmount","3.00","quantity",2,"dimensions",Map.of("diameter","2.00"),"volume","9876.54","unitPrice","21.00","totalPrice","42.00","rule",Map.of("basePrice","1111.11","piValue","3.141592")))));
  var png = new java.io.ByteArrayOutputStream();
  javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(2,2,java.awt.image.BufferedImage.TYPE_INT_RGB),"png",png);
  when(service.quotationImage(1L,1)).thenReturn(png.toByteArray());
  var response=new MockHttpServletResponse();new DashboardController(service).download(1L,7L,response);
  try(var book=new XSSFWorkbook(new ByteArrayInputStream(response.getContentAsByteArray()))){
   var text=new StringBuilder();for(var row:book.getSheetAt(0))for(var cell:row)text.append(cell.getStringCellValue()).append('\n');
   for(String hidden:List.of("产品体积","基础单价","π值","9876.54","1111.11","3.141592"))assertFalse(text.toString().contains(hidden),hidden);
   assertTrue(text.toString().contains("42.00"));assertTrue(text.toString().contains("损失费用（元）：3.00"));assertTrue(text.toString().contains("直径：2.00"));
  }
 }
}
