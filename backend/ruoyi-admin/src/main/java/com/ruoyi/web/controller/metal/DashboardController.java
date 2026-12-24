package com.ruoyi.web.controller.metal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import com.ruoyi.common.constant.HttpStatus;
import com.ruoyi.common.exception.ServiceException;
import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;
import com.ruoyi.common.annotation.Log;
import com.ruoyi.common.enums.BusinessType;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.metal.catalog.QuotationSaveRequest;
import com.ruoyi.metal.service.DashboardService;
/**
 * 首页概览与报价单 HTTP 接口，负责请求映射、参数校验和接口权限声明，业务处理交给对应服务。
 */
@RestController @RequestMapping("/metal")
public class DashboardController extends BaseController {
 private final DashboardService service;public DashboardController(DashboardService service){this.service=service;}
 /**
  * 获取当前用户可访问的首页概览数据。
  */
 @GetMapping("/dashboard") @PreAuthorize("@ss.hasPermi('metal:dashboard:list')") public AjaxResult dashboard(@RequestParam(required=false) Long factoryId){return success(service.dashboard(factoryId));}
 @GetMapping("/dashboard/factories") @PreAuthorize("@ss.hasPermi('metal:dashboard:list')") public AjaxResult dashboardFactories(){return success(service.dashboardFactories());}
 @GetMapping("/dashboard/production-progress") @PreAuthorize("@ss.hasPermi('metal:dashboard:list')")
 public AjaxResult productionProgress(@RequestParam(required=false) Long factoryId,@RequestParam(defaultValue="1") int pageNum,@RequestParam(defaultValue="3") int pageSize,@RequestParam(required=false) String orderNo,@RequestParam(required=false) String status){return success(service.productionProgress(factoryId,pageNum,pageSize,orderNo,status));}
 /**
  * 获取当前用户可访问的工厂选项。
  */
 @GetMapping("/quotation/factories") @PreAuthorize("@ss.hasPermi('metal:quotation:list')") public AjaxResult factories(){return success(service.quotationFactories());}
 /**
  * 保存报价单并返回保存结果。
  */
 @PostMapping("/quotation/save") @PreAuthorize("@ss.hasPermi('metal:quotation:add')") @Log(title="保存报价单",businessType=BusinessType.INSERT) public AjaxResult save(@Valid @RequestBody QuotationSaveRequest input){
  List<Map<String, String>> fields = new ArrayList<>();
  List<Map<String,Object>> weightChanges = new ArrayList<>();
  Supplier<List<Map<String, Object>>> price = () -> priceItems(input, fields, weightChanges);
  try {
   try {
    return success(service.saveQuotation(input, price));
   } catch (org.springframework.dao.DuplicateKeyException | org.springframework.dao.PessimisticLockingFailureException conflict) {
    return success(service.saveQuotation(input, price));
   }
  } catch (ServiceException failure) {
   if (fields.isEmpty() && !weightChanges.isEmpty()) {
    return AjaxResult.error(409, failure.getMessage()).put("weightChanges", weightChanges);
   }
   if (fields.isEmpty()) {
    throw failure;
   }
   return AjaxResult.error(failure.getCode() == null ? HttpStatus.ERROR : failure.getCode(), failure.getMessage()).put("fieldErrors", fields);
  }
 }
 private List<Map<String, Object>> priceItems(QuotationSaveRequest input, List<Map<String, String>> fields, List<Map<String,Object>> weightChanges) {
  List<Map<String, Object>> items = new ArrayList<>();
  ServiceException first = null;
  for (int index = 0; index < input.items().size(); index++) {
   try {
    var line = input.items().get(index);
    var priced = service.priceItem(line, input.factoryId());
    items.add(priced);
    if (line.weight() == null && (line.expectedUnitWeight() == null ||
        new java.math.BigDecimal(line.expectedUnitWeight()).compareTo(new java.math.BigDecimal(priced.get("unitWeight").toString())) != 0)) {
     weightChanges.add(Map.of("index",index,"unitWeight",priced.get("unitWeight"),"totalPrice",priced.get("totalPrice")));
    }
   } catch (ServiceException failure) {
    String message = "第" + (index + 1) + "项商品：" + failure.getMessage();
    fields.add(Map.of("field", "items[" + index + "]", "code", "INVALID_ITEM", "message", message));
    if (first == null) {
     first = new ServiceException(message, failure.getCode());
    }
   }
  }
  if (first != null) {
   throw first;
  }
  if (!weightChanges.isEmpty()) throw new ServiceException("自动净重已更新，请核对重量和金额后再次计算",409);
  return items;
 }
 @GetMapping("/quotation/orders") @PreAuthorize("@ss.hasPermi('metal:quotation:list')")
 public AjaxResult quoteList(@RequestParam(required=false) Long factoryId,@RequestParam(required=false) String quoteNo,@RequestParam(defaultValue="1") int pageNum,@RequestParam(defaultValue="16") int pageSize){var result=service.quotationList(factoryId,quoteNo,pageNum,pageSize);return success().put("rows",result.get("rows")).put("total",result.get("total"));}
 /**
  * 查询指定报价单详情。
  */
 @GetMapping("/quotation/orders/{id}") @PreAuthorize("@ss.hasPermi('metal:quotation:list')") public AjaxResult quote(@PathVariable Long id,@RequestParam(required=false) Long factoryId){return success(service.quotation(id,factoryId));}

 /**
  * 生成并下载指定报价单文件。
  */
 @GetMapping("/quotation/orders/{id}/download")
 @PreAuthorize("@ss.hasPermi('metal:quotation:list')")
 @Log(title="下载报价单",businessType=BusinessType.EXPORT,isSaveResponseData=false)
 public void download(@PathVariable Long id,@RequestParam(required=false) Long factoryId,HttpServletResponse response)throws Exception {
  var quote=service.quotation(id,factoryId);
  try(var book=new XSSFWorkbook()){
   com.ruoyi.metal.service.QuotationWorkbook.write(book,quote,index->service.quotationImage(id,index));
   response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");response.setHeader("Content-Disposition","attachment; filename="+quote.get("quoteNo")+".xlsx");book.write(response.getOutputStream());
  }
 }
 @GetMapping(value="/quotation/orders/{id}/items/{index}/image",produces="image/png")
 @PreAuthorize("@ss.hasPermi('metal:quotation:list')")
 public byte[] itemImage(@PathVariable Long id,@PathVariable int index,@RequestParam(required=false) Long factoryId,HttpServletResponse response){
  service.quotation(id,factoryId);response.setHeader("Cache-Control","no-store");return service.quotationImage(id,index);
 }
}
