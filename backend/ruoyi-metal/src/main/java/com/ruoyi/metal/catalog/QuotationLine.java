package com.ruoyi.metal.catalog;

import com.ruoyi.metal.service.ProductGeometry;
import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.List;

@Target(ElementType.TYPE_USE)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = QuotationLine.Validator.class)
public @interface QuotationLine {
    String message() default "报价商品字段有误";
    Class<?>[] groups() default {};
    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<QuotationLine, CalculationRequest> {
        @Override
        public boolean isValid(CalculationRequest row, ConstraintValidatorContext context) {
            if (row == null) return true;
            var errors = new LinkedHashMap<String,String>();
            if (row.processingType() == null) errors.put("processingType", "请选择加工类型");
            if (row.feeUnit() == null) errors.put("feeUnit", "请选择计费类别");
            if (row.metalTypeId() == null) errors.put("metalTypeId", "请选择金属类型");
            if (row.productType() == null || !ProductGeometry.FIELDS.containsKey(row.productType())) errors.put("productType", "请选择有效产品类型");
            if (row.processingPrice() == null) errors.put("processingPrice", "请填写加工单价");
            if (row.lossRate() == null) errors.put("lossRate", "请填写理论损耗率");
            else if (number(row.lossRate()) && new BigDecimal(row.lossRate()).compareTo(BigDecimal.valueOf(100)) > 0) errors.put("lossRate", "理论损耗率不得超过100%");
            if ("DIRECT_CUSTOM".equals(row.processingType()) && row.metalPrice() == null) errors.put("metalPrice", "请填写金属单价");
            if ("SHORTAGE_CUSTOM".equals(row.processingType()) && (row.advanceWeight() == null || zero(row.advanceWeight()))) errors.put("advanceWeight", "预计垫料重量须大于零");
            if (zero(row.weight())) errors.put("weight", "单件理论净重须大于零");
            if (row.dimensions() != null && row.productType() != null) {
                for (String key : ProductGeometry.fields(row.productType(),row.dimensions())) {
                    if (key.equals("outerDiameter") || key.equals("upperOuterDiameter") || key.equals("angle")) continue;
                    String value = row.dimensions().get(key);
                    if (!number(value) || zero(value)) {
                        errors.put("dimensions."+key, ProductGeometry.label(row.productType(),key)+"填写有误");
                    }
                }
            }
            if (errors.isEmpty()) return true;
            context.disableDefaultConstraintViolation();
            errors.forEach((field,message)->context.buildConstraintViolationWithTemplate(message).addPropertyNode(field).addConstraintViolation());
            return false;
        }

        private static boolean number(String value) {
            return value != null && value.matches("[0-9]{1,14}(\\.[0-9]{1,6})?");
        }

        private static boolean zero(String value) {
            return number(value) && new BigDecimal(value).setScale(2,RoundingMode.HALF_UP).signum() == 0;
        }
    }
}
