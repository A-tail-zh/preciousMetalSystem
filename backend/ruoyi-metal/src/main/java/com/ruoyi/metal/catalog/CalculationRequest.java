package com.ruoyi.metal.catalog;
import java.util.Map;
import jakarta.validation.constraints.*;
public record CalculationRequest(String category, @NotNull Map<String,String> dimensions,
 @NotNull @Min(1) @Max(1000000) Integer quantity, @Positive Long metalTypeId, String productType,
 @Pattern(regexp="MATERIAL_CUSTOM|DIRECT_CUSTOM|SHORTAGE_CUSTOM",message="请选择有效加工类型") String processingType,
 @Pattern(regexp="[0-9]{1,14}(\\.[0-9]{1,6})?",message="损耗百分比须为非负十进制数字") String lossRate,
 @Pattern(regexp="[0-9]{1,14}(\\.[0-9]{1,6})?",message="理论成品净重须为正数") String weight,
 @Pattern(regexp="PIECE|WEIGHT",message="请选择按件或按克") String feeUnit,
 @Pattern(regexp="[0-9]{1,14}(\\.[0-9]{1,6})?",message="加工单价须为非负十进制数字") String processingPrice,
 @Pattern(regexp="[0-9]{1,14}(\\.[0-9]{1,6})?",message="金属单价须为非负十进制数字") String metalPrice,
 @Pattern(regexp="[0-9]{1,14}(\\.[0-9]{1,6})?",message="预计垫料重量须为正数") String advanceWeight,
 @Pattern(regexp="[0-9]{1,14}(\\.[0-9]{1,6})?",message="预览净重须为有效重量") String expectedUnitWeight) {
 public CalculationRequest(String category,Map<String,String> dimensions,Integer quantity,Long metalTypeId,String productType,String processingType,String lossRate,String weight,String feeUnit,String processingPrice,String metalPrice,String advanceWeight){
  this(category,dimensions,quantity,metalTypeId,productType,processingType,lossRate,weight,feeUnit,processingPrice,metalPrice,advanceWeight,null);
 }
 public CalculationRequest(String category,Map<String,String> dimensions,Integer quantity,Long metalTypeId,String productType){this(category,dimensions,quantity,metalTypeId,productType,null,null,null,null,null,null,null);}
 public CalculationRequest(String category,Map<String,String> dimensions,Integer quantity){this(category,dimensions,quantity,null,null);}
}
