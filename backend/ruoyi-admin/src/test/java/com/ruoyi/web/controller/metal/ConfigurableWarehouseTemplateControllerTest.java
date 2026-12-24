package com.ruoyi.web.controller.metal;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import com.ruoyi.metal.service.*;
import com.ruoyi.metal.security.FactoryScope;
import jakarta.validation.Validator;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class ConfigurableWarehouseTemplateControllerTest {
 @Test void importReportsMultipleCellsAndPreservesPhysicalRowsAcrossBlanks() throws Exception {
  var imports = mock(WarehouseImportService.class);
  try (var validators = jakarta.validation.Validation.buildDefaultValidatorFactory();
       var book = new XSSFWorkbook(); var bytes = new java.io.ByteArrayOutputStream()) {
   var controller = new WarehouseImportController(validators.getValidator(), mock(FactoryScope.class), imports, mock(OutboundDraftService.class));
   var columns = WarehouseTemplateLayout.inbound("FINISHED_IN", false);
   var sheet = book.createSheet();
   var header = sheet.createRow(0);
   var second = sheet.createRow(1);
   var fourth = sheet.createRow(3);
   for (int i = 0; i < columns.size(); i++) {
    var column = columns.get(i);
    header.createCell(i).setCellValue(column.label());
    if (Set.of("netWeight", "quantity").contains(column.key())) {
     second.createCell(i).setCellValue("bad");
    }
    if ("remark".equals(column.key())) {
     second.createCell(i).setCellValue("X".repeat(501));
     fourth.createCell(i).setCellValue("缺少净重");
    }
   }
   book.write(bytes);
   var file = new org.springframework.mock.web.MockMultipartFile("file", "items.xlsx", null, bytes.toByteArray());
   var response = controller.parse(file, 1L, 2L, "FINISHED_IN", null, null, null, null, null, null);
   var fields = (List<?>) response.get("fieldErrors");
   assertEquals(List.of("rows[1].netWeight", "rows[1].quantity", "rows[1].remark", "rows[3].netWeight"),
       fields.stream().map(error -> ((Map<?,?>) error).get("field")).toList());
   assertTrue(((Map<?,?>) fields.get(3)).get("message").toString().contains("第4行"));
   verifyNoInteractions(imports);
  }
 }
 @Test void boundRawReturnDownloadDelegatesToItsActualSourceColumns()throws Exception{
  var service=mock(WarehouseImportService.class);when(service.templateColumns("RAW_RETURN",7L,19L)).thenReturn(WarehouseTemplateLayout.raw("RAW_RETURN",true));
  var controller=new WarehouseImportController(mock(Validator.class),mock(FactoryScope.class),service,mock(OutboundDraftService.class));var response=new MockHttpServletResponse();controller.template("RAW_RETURN",true,7L,19L,response);
  try(var workbook=new XSSFWorkbook(new java.io.ByteArrayInputStream(response.getContentAsByteArray()))){assertEquals("数量(件)",workbook.getSheetAt(0).getRow(0).getCell(2).getStringCellValue());}
  verify(service).templateColumns("RAW_RETURN",7L,19L);
 }
 @Test void rawProcessDownloadDelegatesRealFactoryAndBatchToTheService()throws Exception{
  var service=mock(WarehouseImportService.class);when(service.templateColumns("RAW_PROCESS_IN",7L,19L)).thenReturn(List.of(new WarehouseTemplateLayout.Column("referenceId","物料／产品ID"),new WarehouseTemplateLayout.Column("netWeight","实测净重(g)"),new WarehouseTemplateLayout.Column("quantity","数量(件)")));
  var controller=new WarehouseImportController(mock(Validator.class),mock(FactoryScope.class),service,mock(OutboundDraftService.class));var response=new MockHttpServletResponse();controller.template("RAW_PROCESS_IN",true,7L,19L,response);
  try(var workbook=new XSSFWorkbook(new java.io.ByteArrayInputStream(response.getContentAsByteArray()))){assertEquals("数量(件)",workbook.getSheetAt(0).getRow(0).getCell(2).getStringCellValue());}
  verify(service).templateColumns("RAW_PROCESS_IN",7L,19L);
 }
 @Test void oldJavaCallAndOrdinaryRawDownloadKeepTheOriginalColumns()throws Exception{
  var service=mock(WarehouseImportService.class);var controller=new WarehouseImportController(mock(Validator.class),mock(FactoryScope.class),service,mock(OutboundDraftService.class));var response=new MockHttpServletResponse();controller.template("RAW_PROCESS_IN",true,7L,response);
  try(var workbook=new XSSFWorkbook(new java.io.ByteArrayInputStream(response.getContentAsByteArray()))){for(var cell:workbook.getSheetAt(0).getRow(0))assertFalse(cell.getStringCellValue().contains("数量"));}
  verify(service,never()).templateColumns(any(),any(),any());
 }
}
