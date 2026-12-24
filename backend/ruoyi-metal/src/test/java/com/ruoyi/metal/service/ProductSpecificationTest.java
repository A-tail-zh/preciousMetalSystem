package com.ruoyi.metal.service;
import java.util.*;
import java.math.BigDecimal;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.metal.catalog.*;
import com.ruoyi.metal.mapper.ProductMapper;
import com.ruoyi.metal.security.FactoryScope;
import org.springframework.jdbc.core.JdbcTemplate;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class ProductSpecificationTest {
 private ProductRecord row(String category) {
  var row=new ProductRecord();row.setFactoryId(7L);row.setProductType(category);row.setCategory("铱"+category);var dimensions=new HashMap<String,String>();
  for(String key:ProductGeometry.FIELDS.get(category))dimensions.put(key,"0.2");
  if(dimensions.containsKey("outerDiameter"))dimensions.put("outerDiameter","10");
  row.setDimensions(dimensions);return row;
 }
 private ProductService service(ProductMapper mapper) {
  var rules=mock(QuoteRuleService.class);var rule=new QuoteRule();rule.setPiValue(new BigDecimal("3.141593"));when(rules.get()).thenReturn(rule);when(rules.metalName(any())).thenReturn("铱");when(rules.rule(any())).thenReturn(Map.of("density","2"));when(rules.pi(any())).thenReturn(rule.getPiValue());when(rules.volumeRuleForMetal(any())).thenReturn(Map.of("piValue","3.14","curvedBottomFactor","1.03"));
  return new ProductService(mapper,FactoryCatalogTestFixtures.scope(),FactoryCatalogTestFixtures.productTypes(mock(JdbcTemplate.class)),rules,mock(StorageConfigurationService.class));
 }
 @Test void allCategoriesIncludeEveryDimensionInFixedOrderWithinStorageLimit() {
  for(String category:ProductTypes.ALL){
   var row=row(category);String text=ProductService.specification(row);
   for(String key:ProductGeometry.FIELDS.get(category))assertTrue(text.contains(ProductGeometry.label(category,key)),category+" "+key);
   row.getDimensions().replaceAll((k,v)->"angle".equals(k)?"89.99":"19999999999999.99");
   row.setDimensions(ProductGeometry.normalize(category,row.getDimensions()));
   assertTrue(ProductService.specification(row).length()<=200,category);
  }
 }
 @Test void createAndEditAlwaysReplaceCallerSpecification() {
  var service=service(mock(ProductMapper.class));var row=new ProductRecord();row.setFactoryId(7L);row.setMetalTypeId(1L);row.setProductType("平底坩埚");row.setDimensions(ProductGeometryTest.FLAT);row.setSpecification("arbitrary input");service.prepare(row,null);
  assertEquals("内径2cm；壁厚0.5cm；外径3cm；内高3cm；底厚1cm",row.getSpecification());
  var old=new ProductRecord();old.setFactoryId(7L);old.setCalculationVersion(2);old.setCategory(row.getCategory());old.setDimensions(row.getDimensions());
  row.setProductType("销子");row.setCategory("铱销子");row.setWeight(BigDecimal.ONE);row.setDimensions(Map.of("diameter","2.000000","length","10.50"));row.setSpecification("old text");service.prepare(row,old);
  assertEquals("直径2cm；长度10.5cm",row.getSpecification());
 }
 @Test void detailKeepsSavedSpecificationWithoutRewritingTheRecord() {
  var mapper=mock(ProductMapper.class);var row=row("环形靶材/环");row.setId(7L);row.setSpecification("legacy text");when(mapper.detail(7L)).thenReturn(row);
  assertEquals("legacy text",service(mapper).detail(7L).getSpecification());verify(mapper,never()).update(any());
 }
 @Test void jsonIgnoresInputSpecificationButIncludesGeneratedOutput() throws Exception {
  var json=new ObjectMapper();var row=json.readValue("{\"specification\":\"untrusted input\"}",ProductRecord.class);assertNull(row.getSpecification());
  row.setSpecification("直径2cm；长度10.5cm");assertEquals(row.getSpecification(),json.readTree(json.writeValueAsString(row)).get("specification").asText());
 }
}
