package com.ruoyi.metal.service;

import java.math.*;
import java.util.*;
import com.ruoyi.common.exception.ServiceException;

/** Version 2 geometry shared by product saves, previews and weight trials. */
public final class ProductGeometry {
    private ProductGeometry() {}
    public static final Map<String,List<String>> FIELDS=Map.ofEntries(
        Map.entry("平底坩埚", List.of("innerDiameter", "wallThickness", "outerDiameter", "innerHeight", "bottomThickness")),
        Map.entry("梯形坩埚", List.of("upperInnerDiameter", "upperWallThickness", "upperOuterDiameter", "upperInnerHeight", "lowerInnerDiameter", "lowerInnerHeight", "lowerWallThickness", "bottomThickness", "angle")),
        Map.entry("弧底坩埚", List.of("innerDiameter", "wallThickness", "outerDiameter", "straightHeight", "height", "rHeight")),
        Map.entry("方形坩埚", List.of("bottomThickness", "wallThickness", "innerLength", "innerWidth", "innerHeight")),
        Map.entry("实心杆", List.of("coldDiameter", "coldLength", "middleDiameter", "middleLength", "hotDiameter", "hotLength")),
        Map.entry("空心管", List.of("innerDiameter", "wallThickness", "outerDiameter", "length")),
        Map.entry("圆形靶材", List.of("diameter", "thickness")),
        Map.entry("方形靶材/方形盖", List.of("length", "width", "thickness")),
        Map.entry("环形靶材/环", List.of("innerDiameter", "wallThickness", "outerDiameter", "thickness")),
        Map.entry("销子", List.of("diameter", "length")),
        Map.entry("后热器/模具", List.of("volume")));
    private static final Map<String,String> LABELS=Map.ofEntries(
        Map.entry("innerDiameter", "内径"),
        Map.entry("outerDiameter", "外径"),
        Map.entry("wallThickness", "壁厚"),
        Map.entry("innerHeight", "内高"),
        Map.entry("bottomThickness", "底厚"),
        Map.entry("upperInnerDiameter", "上内径"),
        Map.entry("upperWallThickness", "上壁厚"),
        Map.entry("upperOuterDiameter", "上外径"),
        Map.entry("upperInnerHeight", "上内高"),
        Map.entry("lowerInnerDiameter", "下内径"),
        Map.entry("lowerInnerHeight", "下内高"),
        Map.entry("lowerWallThickness", "下壁厚"),
        Map.entry("angle", "夹角"),
        Map.entry("straightHeight", "内直壁高"),
        Map.entry("height", "全高"),
        Map.entry("rHeight", "内弧深度（R的高度）"),
        Map.entry("innerLength", "内长"),
        Map.entry("innerWidth", "内宽"),
        Map.entry("coldDiameter", "冷端直径"),
        Map.entry("coldLength", "冷端长度"),
        Map.entry("middleDiameter", "中端直径"),
        Map.entry("middleLength", "中端长度"),
        Map.entry("hotDiameter", "热端直径"),
        Map.entry("hotLength", "热端长度"),
        Map.entry("length", "长度"),
        Map.entry("width", "宽"),
        Map.entry("thickness", "厚度"),
        Map.entry("diameter", "直径"),
        Map.entry("volume", "体积"));
    public static List<String> fields(String type, Map<?,?> dimensions) {
        if ("实心杆".equals(type) && dimensions != null && dimensions.containsKey("diameter")) return List.of("diameter", "length");
        return FIELDS.getOrDefault(type,List.of());
    }
    public static String label(String type,String key) {if("弧底坩埚".equals(type) && "height".equals(key))return "全高（外部）";return LABELS.getOrDefault(key,key);}
    public static String unit(String key) {return "angle".equals(key)?"°":"volume".equals(key)?"cm³":"cm";}
    public static Map<String,String> normalize(String type,Map<String,String> input) {
        var fields = fields(ProductTypes.require(type),input);
        if(input==null || !fields.containsAll(input.keySet())) throw new ServiceException("请核对产品类型和尺寸字段");
        boolean ring = "环形靶材/环".equals(type);
        Map<String,String> result = new LinkedHashMap<>();
        for(String key:fields){
            if(key.equals("outerDiameter") || key.equals("upperOuterDiameter")){
                boolean upper=key.equals("upperOuterDiameter");
                BigDecimal diameter=decimal(result,upper?"upperInnerDiameter":"innerDiameter");
                BigDecimal wall=decimal(result,upper?"upperWallThickness":"wallThickness");
                BigDecimal outer = diameter.add(wall.multiply(BigDecimal.valueOf(2)));
                result.put(key,(ring ? ringDimension(outer,label(type,key)) : BusinessDecimal.round(outer)).toPlainString());
                continue;
            }
            if (key.equals("angle")) {
                BigDecimal difference = decimal(result,"upperInnerDiameter").subtract(decimal(result,"lowerInnerDiameter"));
                if (difference.signum() < 0) {
                    throw new ServiceException("上内径不得小于下内径");
                }
                double radians = Math.atan2(difference.doubleValue(), 2 * decimal(result,"lowerInnerHeight").doubleValue());
                result.put(key, BusinessDecimal.round(BigDecimal.valueOf(Math.toDegrees(radians))).toPlainString());
                continue;
            }
            String text=input.get(key),name=label(type,key);
            if(text==null||!text.matches("[0-9]{1,14}(\\.[0-9]{1,6})?")) throw new ServiceException(name+"须为有效尺寸，最多14位整数、6位小数");
            BigDecimal n=new BigDecimal(text);
            n=ring ? ringDimension(n,name) : BusinessDecimal.positive(n,name);
            result.put(key,n.toPlainString());
        }
        return result;
    }
    private static BigDecimal ringDimension(BigDecimal value,String name) {
        if (value.signum() <= 0 || value.precision()-value.scale() > 14) {
            throw new ServiceException(name+"须大于0且最多14位整数");
        }
        return value.setScale(Math.max(2,value.stripTrailingZeros().scale()));
    }
    private static BigDecimal decimal(Map<String,String> d,String key){return new BigDecimal(d.get(key));}
    public static BigDecimal volume(String type,Map<String,String> d,BigDecimal pi,BigDecimal factor){
        BigDecimal two=BigDecimal.valueOf(2),value;
        switch(type){
            case "实心杆", "销子" -> {
                BigDecimal diameterSquaredLength = BigDecimal.ZERO;
                if (d.containsKey("diameter")) {
                    diameterSquaredLength = decimal(d,"diameter").pow(2).multiply(decimal(d,"length"));
                } else {
                    for (String end : List.of("cold", "middle", "hot")) {
                        diameterSquaredLength = diameterSquaredLength.add(decimal(d,end+"Diameter").pow(2).multiply(decimal(d,end+"Length")));
                    }
                }
                return diameterSquaredLength.multiply(new BigDecimal("3.14")).divide(BigDecimal.valueOf(4));
            }
            case "空心管" -> {
                if (pi == null || pi.signum() <= 0) return null;
                value = pi.multiply(decimal(d,"outerDiameter").pow(2).subtract(decimal(d,"innerDiameter").pow(2)))
                        .multiply(decimal(d,"length")).divide(two);
            }
            case "圆形靶材" -> {
                if (pi == null || pi.signum() <= 0) return null;
                value = pi.multiply(decimal(d,"diameter").divide(two).pow(2)).multiply(decimal(d,"thickness"));
            }
            case "梯形坩埚" -> {
                if (pi == null || pi.signum() <= 0) return null;
                BigDecimal upper = decimal(d,"upperInnerDiameter").divide(two);
                BigDecimal lower = decimal(d,"lowerInnerDiameter").divide(two);
                BigDecimal outerUpper = upper.add(decimal(d,"upperWallThickness"));
                BigDecimal outerLower = lower.add(decimal(d,"lowerWallThickness"));
                BigDecimal straight = outerUpper.pow(2).subtract(upper.pow(2)).multiply(decimal(d,"upperInnerHeight"));
                BigDecimal bottom = outerLower.pow(2).multiply(decimal(d,"bottomThickness"));
                BigDecimal shell = frustumSection(outerUpper,outerLower).subtract(frustumSection(upper,lower))
                        .multiply(decimal(d,"lowerInnerHeight"));
                // Keep the factor of three until the final division so intermediate rounding cannot change the weight.
                BigDecimal three = BigDecimal.valueOf(3);
                value = straight.add(bottom).multiply(three).add(shell).multiply(pi).divide(three,2,RoundingMode.HALF_UP);
            }
            case "后热器/模具" -> value=decimal(d,"volume");
            case "方形靶材/方形盖" -> value=decimal(d,"length").multiply(decimal(d,"width")).multiply(decimal(d,"thickness"));
            case "方形坩埚" -> {
                BigDecimal l=decimal(d,"innerLength"),w=decimal(d,"innerWidth"),h=decimal(d,"innerHeight");
                BigDecimal sides=decimal(d,"wallThickness").multiply(two);
                value=l.add(sides).multiply(w.add(sides)).multiply(h.add(decimal(d,"bottomThickness"))).subtract(l.multiply(w).multiply(h));
            }
            case "环形靶材/环","平底坩埚","弧底坩埚" -> {
                if(pi==null||pi.signum()<=0)return null;
                BigDecimal inner=decimal(d,"innerDiameter"),outer=decimal(d,"outerDiameter");
                if(type.equals("环形靶材/环")){
                    value=outer.divide(two).pow(2).subtract(inner.divide(two).pow(2)).multiply(pi).multiply(decimal(d,"thickness"));
                    break;
                }
                boolean curved=type.equals("弧底坩埚");
                BigDecimal innerHeight=curved ? decimal(d,"straightHeight").add(decimal(d,"rHeight")) : decimal(d,"innerHeight");
                BigDecimal bottom=curved ? decimal(d,"height").subtract(innerHeight) : decimal(d,"bottomThickness");
                if(bottom.signum()<=0)throw new ServiceException("全高必须大于直壁高与内弧深度之和，以保证底厚大于0");
                value=inner.add(outer).divide(two).multiply(pi).multiply(decimal(d,"wallThickness")).multiply(innerHeight)
                    .add(outer.divide(two).pow(2).multiply(pi).multiply(bottom));
                if(curved){
                    if(factor==null)return null;
                    if(factor.signum()<=0)throw new ServiceException("弧底系数须大于0");
                    value=value.multiply(factor);
                }
            }
            default -> {ProductTypes.require(type);return null;} // 客户确认新公式之前使用核定单重。
        }
        return BusinessDecimal.positive(value,"计算体积");
    }
    private static BigDecimal frustumSection(BigDecimal upper, BigDecimal lower) {
        return upper.pow(2).add(upper.multiply(lower)).add(lower.pow(2));
    }

    public static BigDecimal weight(BigDecimal volume,Object density){return volume==null||density==null?null:BusinessDecimal.positive(volume.multiply(new BigDecimal(density.toString())),"理论成品净重");}
    public static BigDecimal parameter(Map<String,Object> rule,String key){Object value=rule.get(key);return value==null?null:new BigDecimal(value.toString());}
    public static String specification(String type,Map<String,String> dimensions){
        ProductTypes.require(type);
        if (dimensions == null || fields(type,dimensions).stream().filter(k->!k.equals("angle")).anyMatch(key -> dimensions.get(key) == null)) {
            throw new ServiceException("产品规格缺少尺寸");
        }
        return fields(type,dimensions).stream().filter(dimensions::containsKey).map(k->label(type,k)+new BigDecimal(dimensions.get(k)).stripTrailingZeros().toPlainString()+unit(k)).collect(java.util.stream.Collectors.joining("；"));
    }
}
