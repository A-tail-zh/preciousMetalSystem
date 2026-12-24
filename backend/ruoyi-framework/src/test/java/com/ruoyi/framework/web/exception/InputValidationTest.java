package com.ruoyi.framework.web.exception;
import com.ruoyi.metal.catalog.WorkOrderRequest;
import com.ruoyi.metal.catalog.WarehouseRequests;
import org.junit.jupiter.api.Test;
import org.springframework.validation.BeanPropertyBindingResult;
import static org.junit.jupiter.api.Assertions.*;
class InputValidationTest {
 @Test void incomingWeightsKeepNullAndZeroAndRejectMalformedTokens()throws Exception {
  for(Class<?> type:new Class<?>[]{WorkOrderRequest.class,WorkOrderRequest.IncomingWeightChange.class}){
   for(String value:new String[]{"null","0","\"123.456\""})assertTrue(InputPayloadValidation.check(InputPayloadValidation.parse("{\"customerIncomingWeight\":"+value+"}"),type).isEmpty());
   for(String value:new String[]{"\"\"","\"1e3\"","1e3","true"}){
    var errors=InputPayloadValidation.check(InputPayloadValidation.parse("{\"customerIncomingWeight\":"+value+"}"),type);
    assertEquals("customerIncomingWeight",errors.get(0).get("field"));assertTrue(errors.get(0).get("message").startsWith("客户来料净重"));
   }
  }
 }
 @Test void blankProductionValuesReturnBothFieldErrors() throws Exception {
  String json = """
      {"taskType":"PRODUCTION","items":[{"materialId":"","plannedInputWeight":""}]}
      """;
  var errors = InputPayloadValidation.check(InputPayloadValidation.parse(json), WorkOrderRequest.class);
  assertEquals(java.util.List.of("items[0].materialId", "items[0].plannedInputWeight"),
      errors.stream().map(error -> error.get("field")).toList());
 }
 @Test void rawAndOtherDecimalFieldsKeepStrictValidation()throws Exception {
  for(String value:new String[]{"\"\"", "\"1e3\"", "1e3"})assertFalse(InputPayloadValidation.check(InputPayloadValidation.parse("{\"taskType\":\"RAW_PROCESSING\",\"items\":[{\"plannedInputWeight\":"+value+"}]}"),WorkOrderRequest.class).isEmpty());
  assertFalse(InputPayloadValidation.check(InputPayloadValidation.parse("{\"items\":[{\"plannedInputWeight\":\"1e3\"}]}"),WorkOrderRequest.class).isEmpty());
  assertFalse(InputPayloadValidation.check(InputPayloadValidation.parse("{\"lines\":[{\"netWeight\":\"\"}]}"),WarehouseRequests.Order.class).isEmpty());
  var errors=InputPayloadValidation.check(InputPayloadValidation.parse("{\"taskType\":\"RAW_PROCESSING\",\"items\":[{\"plannedInputWeight\":\"\"}]}"),WorkOrderRequest.class);assertTrue(errors.get(0).get("message").startsWith("计划投入净重"));
 }
 @Test void quotationDecimalsRejectScientificNumericTokensBeforeStringBinding()throws Exception {for(String key:new String[]{"processingPrice","metalPrice","advanceWeight","lossRate","weight"})for(String token:new String[]{"1e2","1e0","1E-2","-0.004","1.1234567"}){var errors=InputPayloadValidation.check(InputPayloadValidation.parse("{\"items\":[{\""+key+"\":"+token+"}]}"),com.ruoyi.metal.catalog.QuotationSaveRequest.class);assertEquals("items[0]."+key,errors.get(0).get("field"));}assertTrue(InputPayloadValidation.check(InputPayloadValidation.parse("{\"items\":[{\"processingPrice\":10.123456,\"lossRate\":0}]}"),com.ruoyi.metal.catalog.QuotationSaveRequest.class).isEmpty());}

 @Test void rejectsFractionalPieceBeforeJacksonCanTruncate()throws Exception {assertFalse(InputPayloadValidation.check(InputPayloadValidation.parse("{\"items\":[{\"quantity\":1.5}]}"),WorkOrderRequest.class).isEmpty());}
 @Test void rejectsExponentsInNumbersAndStrings()throws Exception {for(String n:new String[]{"1e2","\"1e2\""})assertFalse(InputPayloadValidation.check(InputPayloadValidation.parse("{\"lines\":[{\"netWeight\":"+n+"}]}"),WarehouseRequests.Order.class).isEmpty());}
 @Test void keepsExactDecimalAndStringIds()throws Exception {assertTrue(InputPayloadValidation.check(InputPayloadValidation.parse("{\"warehouseId\":\"9007199254740993\",\"lines\":[{\"netWeight\":\"99999999999999.123456\",\"quantity\":2}]}"),WarehouseRequests.Order.class).isEmpty());}
 @Test void responseContainsEveryInvalidFieldAcrossLines() throws Exception {
  String json = "{\"lines\":[{\"quantity\":1.5},{\"netWeight\":\"1e2\"}]}";
  var errors = InputPayloadValidation.check(InputPayloadValidation.parse(json), WarehouseRequests.Order.class);
  assertEquals(java.util.Set.of("lines[0].quantity", "lines[1].netWeight"),
      errors.stream().map(error -> error.get("field")).collect(java.util.stream.Collectors.toSet()));
  assertEquals(errors, InputValidationErrors.response(errors).get("fieldErrors"));
 }
 @Test void fieldErrorsAreNotTruncatedAtOneHundred() throws Exception {
  String lines = String.join(",", java.util.Collections.nCopies(101, "{\"quantity\":1.5}"));
  var errors = InputPayloadValidation.check(InputPayloadValidation.parse("[" + lines + "]"), WarehouseRequests.Line[].class);
  assertEquals(101, errors.size());
  assertEquals("[100].quantity", errors.get(100).get("field"));
 }
 @Test void nestedErrorsHaveOriginalPaths()throws Exception {var e=InputPayloadValidation.check(InputPayloadValidation.parse("{\"items\":[{\"quantity\":\"3.1\"}]}"),WorkOrderRequest.class);assertEquals("items[0].quantity",e.get(0).get("field"));}
 @Test void rejectsIntegerOverflowAndBooleans()throws Exception {for(String n:new String[]{"2147483648","true","\"NaN\""})assertFalse(InputPayloadValidation.check(InputPayloadValidation.parse("{\"items\":[{\"quantity\":"+n+"}]}"),WorkOrderRequest.class).isEmpty());}
 @Test void optionalNullIsNotChanged()throws Exception {assertTrue(InputPayloadValidation.check(InputPayloadValidation.parse("{\"completedQuantity\":null,\"lines\":[{\"purity\":null}]}"),WarehouseRequests.Order.class).isEmpty());}
 @Test void errorsAreChineseAndDoNotContainRejectedValues(){var b=new BeanPropertyBindingResult(new Object(),"order");b.rejectValue("", "NotBlank", "must not be blank");var response=InputValidationErrors.from(b);assertNotNull(response.get("fieldErrors"));assertFalse(response.get("msg").toString().contains("must"));}
 @Test void fractionalArrayIntegerIsRejected()throws Exception {assertFalse(InputPayloadValidation.check(InputPayloadValidation.parse("[{\"quantity\":1.25}]"),WarehouseRequests.Line[].class).isEmpty());}
 @Test void invalidDatesCannotBeCoerced()throws Exception {for(String value:new String[]{"2026-02-30","2026-13-01","2026-1-1"})assertFalse(InputPayloadValidation.check(InputPayloadValidation.parse("{\"orderDate\":\""+value+"\"}"),WorkOrderRequest.class).isEmpty());}
 @Test void exactDatesAndEmptyOptionalFieldsRemainValid()throws Exception {assertTrue(InputPayloadValidation.check(InputPayloadValidation.parse("{\"orderDate\":\"2026-02-28\",\"items\":[{\"plans\":[{\"startTime\":\"2026-02-28 12:30:00\"}]}]}"),WorkOrderRequest.class).isEmpty());}
 @Test void queryErrorsDoNotEchoInternalTypesOrValues(){var e=new org.springframework.web.method.annotation.MethodArgumentTypeMismatchException("private-value",Long.class,"factoryId",null,new IllegalArgumentException());var result=new GlobalExceptionHandler().handleMethodArgumentTypeMismatchException(e,org.mockito.Mockito.mock(jakarta.servlet.http.HttpServletRequest.class));assertFalse(result.get("msg").toString().contains("private-value"));assertFalse(result.get("msg").toString().contains("java.lang"));}
 @Test void allScientificNumericTokensAreRejectedBeforeNormalization()throws Exception {for(String token:new String[]{"1e0","1e-1","1.0e-2","1E+2"}){assertFalse(InputPayloadValidation.check(InputPayloadValidation.parse("{\"lines\":[{\"netWeight\":"+token+"}]}"),WarehouseRequests.Order.class).isEmpty());assertFalse(InputPayloadValidation.check(InputPayloadValidation.parse("{\"dimensions\":{\"diameter\":"+token+"}}"),com.ruoyi.metal.catalog.CalculationRequest.class).isEmpty());}}
 @Test void nullPrimitiveDoesNotSilentlyBecomeZero()throws Exception {assertFalse(InputPayloadValidation.check(InputPayloadValidation.parse("{\"plannedQuantity\":null}"),WarehouseRequests.Batch.class).isEmpty());}
 public record Toggle(Boolean enabled){}
 @Test void numericBooleanDoesNotSilentlyBecomeTrue()throws Exception {assertFalse(InputPayloadValidation.check(InputPayloadValidation.parse("{\"enabled\":1}"),Toggle.class).isEmpty());assertTrue(InputPayloadValidation.check(InputPayloadValidation.parse("{\"enabled\":true}"),Toggle.class).isEmpty());}
}
