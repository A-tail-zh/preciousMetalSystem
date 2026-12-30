package com.ruoyi.web.controller.metal;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import com.ruoyi.metal.service.DashboardService;
import com.ruoyi.metal.service.QuotationWordDocument;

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
 @Test void wordExportCopiesTemplateAndFillsValues()throws Exception{
  var item=new java.util.LinkedHashMap<String,Object>();
  item.put("category","铱销子");item.put("processingTypeName","欠料定制");item.put("quantity",10);item.put("dimensionFields",List.of());item.put("dimensions",Map.of());
  item.put("lossRate","5");item.put("lossWeight","50.00");item.put("unitWeight","100.00");item.put("totalWeight","1000.00");item.put("processingPrice","4.00");item.put("metalPrice","380.00");item.put("totalPrice","4200.00");
  var quote=new java.util.LinkedHashMap<String,Object>();
  quote.put("quoteNo","QT-NEW");quote.put("factoryName","测试厂");quote.put("createTime","2026-12-28 10:00:00");quote.put("totalPrice","4200.00");
  quote.put("productionCycle","30个工作日");quote.put("metalPriceValidity","24小时");quote.put("items",List.of(item));
  var out=new ByteArrayOutputStream();
  QuotationWordDocument.write(out,quote);
  String html=out.toString(StandardCharsets.UTF_8);
  String text=html.replaceAll("(?is)<[^>]+>","");
  assertTrue(html.contains("ProgId"));
  assertTrue(text.contains("报"));
  assertTrue(text.contains("QT-NEW"));
  assertTrue(text.contains("铱销子"));
  assertTrue(text.contains("4200.00"));
  assertTrue(text.contains("小写：4200.00"));
  assertTrue(text.contains("大写：肆仟贰佰元整"));
  assertTrue(text.contains("30个工作日"));
  assertTrue(text.contains("24小时"));
  assertTrue(text.contains("宝鸡铱钌金属材料有限公司"));
  assertTrue(text.contains("一、铱金名称、规格、重量、单价"));
  assertTrue(text.contains("最终以成品实际重量结算。"));
  assertTrue(html.contains("&#9744;") || text.contains("\u2610"));
  assertFalse(html.contains("{{QUOTE_NO}}"));
  assertFalse(html.contains("{{DATA_ROWS}}"));
  assertFalse(html.contains("{{C0}}"));
 }
 @Test void downloadUsesTemplateDocument()throws Exception{
  var service=mock(DashboardService.class);
  var item=new java.util.LinkedHashMap<String,Object>();
  item.put("category","铱杆");item.put("dimensionFields",List.of(Map.of("key","diameter","label","直径","unit","cm")));item.put("processingTypeName","来料定制");
  item.put("quantity",2);item.put("dimensions",Map.of("diameter","2.00"));item.put("unitWeight","21.00");item.put("totalWeight","42.00");item.put("processingPrice","3.00");item.put("totalPrice","42.00");
  var quote=new java.util.LinkedHashMap<String,Object>();
  quote.put("snapshotVersion",2);quote.put("quoteNo","QT-OLD");quote.put("factoryName","历史厂");quote.put("createTime","2026-11-04");quote.put("totalPrice","42.00");
  quote.put("productionCycle","30个工作日");quote.put("metalPriceValidity","24小时");quote.put("items",List.of(item));
  when(service.quotation(1L,7L)).thenReturn(quote);
  var response=new MockHttpServletResponse();new DashboardController(service).download(1L,7L,response);
  assertTrue(response.getContentType().contains("msword"));
  assertTrue(response.getHeader("Content-Disposition").contains("QT-OLD.doc"));
  String html=response.getContentAsString(StandardCharsets.UTF_8);
  String text=html.replaceAll("(?is)<[^>]+>","");
  assertTrue(text.contains("42.00"));assertTrue(text.contains("直径2.00cm")||text.contains("直径"));assertFalse(text.contains("基础单价"));
 }
}
