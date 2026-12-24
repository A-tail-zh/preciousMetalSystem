package com.ruoyi.web.controller.metal;

import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.metal.service.WarehouseCustomerReport;
import java.time.LocalDate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/metal/storage-inventory/customer-account")
public class WarehouseCustomerReportController {
    private final WarehouseCustomerReport report;
    public WarehouseCustomerReportController(WarehouseCustomerReport report){this.report=report;}

    @GetMapping("/materials")
    @PreAuthorize("@ss.hasPermi('metal:inventory:list')")
    public AjaxResult materials(@RequestParam Long factoryId){return AjaxResult.success(report.materials(factoryId));}

    @GetMapping("/{view}")
    @PreAuthorize("@ss.hasPermi('metal:inventory:list') && (#view != 'detail' || @ss.hasPermi('metal:inventory:query'))")
    public AjaxResult list(@PathVariable String view,@RequestParam Long factoryId,@RequestParam long warehouseId,
            @RequestParam(required=false) Long customerId,@RequestParam(required=false) String materialId,
            @RequestParam(defaultValue="false") boolean byMetal,@RequestParam(required=false) String metalTypeId,
            @RequestParam(required=false) Long groupStockId,@RequestParam(required=false) String ledgerVersion,@RequestParam(required=false) LocalDate start,@RequestParam(required=false) LocalDate end,@RequestParam(defaultValue="1") int pageNum){
        return AjaxResult.success(report.rows(factoryId,warehouseId,customerId,view,materialId,byMetal,metalTypeId,groupStockId,start,end,pageNum,ledgerVersion));
    }
    @GetMapping("/{view}/export")
    @PreAuthorize("@ss.hasPermi('metal:inventory:export') && @ss.hasPermi('metal:inventory:list') && (#view != 'detail' || @ss.hasPermi('metal:inventory:query'))")
    public AjaxResult export(@PathVariable String view,@RequestParam Long factoryId,@RequestParam long warehouseId,
            @RequestParam(required=false) Long customerId,@RequestParam(required=false) String materialId,
            @RequestParam(defaultValue="false") boolean byMetal,@RequestParam(required=false) String metalTypeId,
            @RequestParam(required=false) Long groupStockId,@RequestParam(required=false) String ledgerVersion,@RequestParam(required=false) LocalDate start,@RequestParam(required=false) LocalDate end){
        return AjaxResult.success(report.rows(factoryId,warehouseId,customerId,view,materialId,byMetal,metalTypeId,groupStockId,start,end,null,ledgerVersion).rows());
    }
}
