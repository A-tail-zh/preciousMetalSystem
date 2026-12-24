package com.ruoyi.web.controller.metal;

import com.ruoyi.framework.web.service.PermissionService;
import com.ruoyi.metal.service.DashboardService;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DashboardPermissionTest {
 @Configuration @EnableMethodSecurity
 static class Config {
  @Bean(name="ss") PermissionService permissions(){return mock(PermissionService.class);}
  @Bean DashboardService service(){return mock(DashboardService.class);}
  @Bean DashboardController controller(DashboardService service){return new DashboardController(service);}
 }
 @Test void saveReturnsEveryInvalidProductWithItsPositionAndFirstErrorCode() {
  var service = mock(DashboardService.class);
  var item = new com.ruoyi.metal.catalog.CalculationRequest("A", java.util.Map.of(), 1);
  var input = new com.ruoyi.metal.catalog.QuotationSaveRequest("request", 7L, java.util.List.of(item, item));
  when(service.saveQuotation(eq(input), any())).thenAnswer(call -> {
   java.util.function.Supplier<?> prices = call.getArgument(1);
   return prices.get();
  });
  when(service.priceItem(item, 7L)).thenThrow(new com.ruoyi.common.exception.ServiceException("缺少金属", 400),
      new com.ruoyi.common.exception.ServiceException("缺少尺寸", 409));
  var response = new DashboardController(service).save(input);
  assertEquals(400, response.get("code"));
  assertEquals("第1项商品：缺少金属", response.get("msg"));
  assertEquals(java.util.List.of(
      java.util.Map.of("field", "items[0]", "code", "INVALID_ITEM", "message", "第1项商品：缺少金属"),
      java.util.Map.of("field", "items[1]", "code", "INVALID_ITEM", "message", "第2项商品：缺少尺寸")), response.get("fieldErrors"));
 }
 @Test void missingPricingFieldsAreReportedForBothLinesTogether() {
  var lines = java.util.stream.Stream.of("DIRECT_CUSTOM","SHORTAGE_CUSTOM")
      .map(type -> new com.ruoyi.metal.catalog.CalculationRequest(null,java.util.Map.of("volume","10"),1,1L,
          "后热器/模具",type,"5","100",null,null,null,null)).toList();
  var request = new com.ruoyi.metal.catalog.QuotationSaveRequest(java.util.UUID.randomUUID().toString(),1L,lines);
  try (var factory = jakarta.validation.Validation.buildDefaultValidatorFactory()) {
   var binding = new org.springframework.validation.BeanPropertyBindingResult(request,"request");
   new org.springframework.validation.beanvalidation.SpringValidatorAdapter(factory.getValidator()).validate(request,binding);
   var fields = binding.getFieldErrors().stream().map(org.springframework.validation.FieldError::getField).sorted().toList();
   assertEquals(java.util.List.of("items[0].feeUnit","items[0].metalPrice","items[0].processingPrice",
       "items[1].advanceWeight","items[1].feeUnit","items[1].processingPrice"),fields);
  }
 }
 @Test void bothEndpointsRequireTheDashboardGrant(){
  try(var context=new AnnotationConfigApplicationContext(Config.class)){
   var controller=context.getBean(DashboardController.class);var permissions=context.getBean(PermissionService.class);var service=context.getBean(DashboardService.class);
   when(permissions.hasPermi("metal:dashboard:list")).thenReturn(false);
   assertThrows(AccessDeniedException.class,()->controller.dashboard(null));
   assertThrows(AccessDeniedException.class,controller::dashboardFactories);
   assertThrows(AccessDeniedException.class,()->controller.productionProgress(null,1,3,null,null));
   verifyNoInteractions(service);
   when(permissions.hasPermi("metal:dashboard:list")).thenReturn(true);
   controller.dashboard(7L);controller.dashboardFactories();
   controller.productionProgress(7L,1,3,"GD","IN_PROGRESS");
   verify(service).dashboard(7L);verify(service).dashboardFactories();
   verify(service).productionProgress(7L,1,3,"GD","IN_PROGRESS");
  }
 }
}
