package com.ruoyi.metal.service;

import java.util.*;
import java.math.BigDecimal;

import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import com.alibaba.fastjson2.JSON;
import com.ruoyi.metal.catalog.QuoteRule;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.SecurityUtils;

/**
 * 报价规则业务服务，负责业务校验、数据处理和相关持久化操作。
 */
@Service
public class QuoteRuleService {
    private final JdbcTemplate jdbc;
    private final com.ruoyi.metal.security.FactoryScope scope;

    public QuoteRuleService(JdbcTemplate jdbc) { this(jdbc,new com.ruoyi.metal.security.FactoryScope(jdbc,null)); }
    private final TypeManagementService types;
    public QuoteRuleService(JdbcTemplate jdbc,com.ruoyi.metal.security.FactoryScope scope) { this(jdbc,scope,new TypeManagementService(jdbc,scope)); }
    @org.springframework.beans.factory.annotation.Autowired
    public QuoteRuleService(JdbcTemplate jdbc,com.ruoyi.metal.security.FactoryScope scope,TypeManagementService types) { this.jdbc=jdbc;this.scope=scope;this.types=types; }

    /**
     * 读取当前报价规则。
     */
    public QuoteRule get() {
        return jdbc.queryForObject("SELECT base_price,pi_value,version FROM metal_quote_rule WHERE rule_id=1", (r, n) -> {
            QuoteRule q = new QuoteRule();
            q.setBasePrice(r.getBigDecimal(1));
            q.setPiValue(r.getBigDecimal(2));
            q.setVersion(r.getInt(3));
            return q;
        });
    }

    /**
     * 校验版本后保存报价规则。
     */
    @Transactional
    public void update(QuoteRule value) {
        throw new ServiceException("请按金属类型保存密度及加工单价配置");
    }

    public List<Map<String,Object>> metals(){return metals(null);}
    public List<Map<String,Object>> metals(Long requested){
        Long factory=scope.resolveFactory(requested);
        return jdbc.queryForList("SELECT CAST(m.metal_type_id AS CHAR) id,m.name,m.version,CAST(m.factory_id AS CHAR) factoryId,CASE WHEN r.del_flag IN ('0','1') THEN CAST(r.density AS CHAR) END density,COALESCE(r.version,0) densityVersion FROM metal_type m LEFT JOIN metal_type_quote_rule r ON r.metal_type_id=m.metal_type_id WHERE m.factory_id=? ORDER BY m.metal_type_id",factory);
    }
    public String metalName(Long id) {
        scope.catalogFactory("metal",id);
        var rows=jdbc.queryForList("SELECT name FROM metal_type WHERE metal_type_id=?",id);
        if(rows.size()!=1) throw new ServiceException("请选择有效金属类型");
        return rows.get(0).get("name").toString();
    }
    @Transactional
    public String addMetal(String name,Long requested,BigDecimal density) {
        Long factory=scope.resolveFactory(requested);
        String id=types.create("metal",new TypeManagementService.Write(factory,name,null,null)).get("id").toString();
        MaterialService.saveDensity(jdbc,Long.valueOf(id),factory,density,0);
        return id;
    }
    @Transactional
    public void updateDensity(Long id,BigDecimal density,Integer version) {
        MaterialService.saveDensity(jdbc,id,scope.catalogFactory("metal",id),density,version);
    }
    private Long ruleFactory(Long metalTypeId,Long requested){
        Long factory=metalTypeId==null?scope.resolveFactory(requested):scope.catalogFactory("metal",metalTypeId);
        if(requested!=null&&!requested.equals(factory))throw new ServiceException("金属不属于当前工厂",403);
        return factory;
    }
    public List<Map<String,Object>> rules(Long metalTypeId){return rules(metalTypeId,null);}
    public List<Map<String,Object>> rules(Long metalTypeId,Long requested){
        Long factory=ruleFactory(metalTypeId,requested);
        return jdbc.queryForList("SELECT CAST(m.metal_type_id AS CHAR) metalTypeId,m.name metalTypeName,CAST(m.factory_id AS CHAR) factoryId,CASE WHEN r.del_flag IN ('0','1') THEN CAST(r.density AS CHAR) END density,CAST(g.pi_value AS CHAR) piValue,g.version piVersion,CASE WHEN r.del_flag='0' THEN CAST(r.material_price AS CHAR) END materialPrice,CASE WHEN r.del_flag='0' THEN CAST(r.shortage_price AS CHAR) END shortagePrice,CASE WHEN r.del_flag='0' THEN CAST(r.metal_price AS CHAR) END metalPrice,CASE WHEN r.del_flag='0' THEN CAST(r.material_fee_unit AS CHAR) END materialFeeUnit,CASE WHEN r.del_flag='0' THEN CAST(r.shortage_fee_unit AS CHAR) END shortageFeeUnit,COALESCE(r.version,0) version,CASE WHEN r.del_flag='0' THEN 1 ELSE 0 END configured,r.update_time updateTime FROM metal_type m LEFT JOIN metal_type_quote_rule r ON r.metal_type_id=m.metal_type_id JOIN metal_factory_volume_rule g ON g.factory_id=m.factory_id WHERE m.factory_id=?"+(metalTypeId==null?"":" AND m.metal_type_id=?")+" ORDER BY m.metal_type_id",metalTypeId==null?new Object[]{factory}:new Object[]{factory,metalTypeId});
    }
    public List<Map<String,Object>> productRules(Long metalTypeId){return productRules(metalTypeId,null);}
    public List<Map<String,Object>> productRules(Long metalTypeId,Long requested){
        Long factory=ruleFactory(metalTypeId,requested);
        return jdbc.queryForList("SELECT CAST(m.metal_type_id AS CHAR) metalTypeId,m.name metalTypeName,CAST(m.factory_id AS CHAR) factoryId,CASE WHEN r.del_flag IN ('0','1') THEN CAST(r.density AS CHAR) END density,COALESCE(r.version,0) version FROM metal_type m LEFT JOIN metal_type_quote_rule r ON r.metal_type_id=m.metal_type_id WHERE m.factory_id=?"+(metalTypeId==null?"":" AND m.metal_type_id=?")+" ORDER BY m.metal_type_id",metalTypeId==null?new Object[]{factory}:new Object[]{factory,metalTypeId});
    }
    public Map<String,Object> productRule(Long id) {
        if(id==null||id<=0)throw new ServiceException("请选择有效金属类型");
        var rows=productRules(id);
        if(rows.size()!=1)throw new ServiceException("请选择有效金属类型");
        return rows.get(0);
    }
    public Map<String,Object> rule(Long id) {
        metalName(id);
        return rules(id).get(0);
    }
    public java.math.BigDecimal pi(Long id) {
        return new java.math.BigDecimal(volumeRuleForMetal(id).get("piValue").toString());
    }
    public Map<String,Object> volumeRule(){return volumeRule(null);}
    public Map<String,Object> volumeRuleForMetal(Long id){return volumeRule(scope.catalogFactory("metal",id));}
    public Map<String,Object> volumeRule(Long requested){
        Long factory=scope.resolveFactory(requested);
        return requiredVolumeRule("SELECT CAST(factory_id AS CHAR) factoryId,CAST(pi_value AS CHAR) piValue,CAST(curved_bottom_factor AS CHAR) curvedBottomFactor,version,update_time updateTime FROM metal_factory_volume_rule WHERE factory_id=?",factory);
    }
    private Map<String,Object> requiredVolumeRule(String sql,Long factory){
        var rows = jdbc.queryForList(sql, factory);
        if (rows.isEmpty()) {
            throw new ServiceException("工厂体积计算参数缺失，请联系管理员修复", 503);
        }
        return rows.get(0);
    }
    @Transactional(rollbackFor=Exception.class)
    public void updateVolumeRule(com.ruoyi.metal.catalog.VolumeRule value){updateVolumeRule(value,null);}
    @Transactional(rollbackFor=Exception.class)
    public void updateVolumeRule(com.ruoyi.metal.catalog.VolumeRule value,Long requested) {
        if(!SecurityUtils.isAdmin(SecurityUtils.getUserId())&&!SecurityUtils.hasPermi("metal:quote-rule:edit"))throw new ServiceException("没有报价规则修改权限",403);
        Long factory=scope.resolveFactory(requested);scope.lockFactories(List.of(factory));
        var old=requiredVolumeRule("SELECT version,curved_bottom_factor FROM metal_factory_volume_rule WHERE factory_id=? FOR UPDATE",factory);
        if(((Number)old.get("version")).intValue()!=value.version())throw new ServiceException("公共体积参数已被修改，请刷新后重试",409);
        var pi=BusinessDecimal.positive(value.piValue(),"π值");
        if(pi.precision()-pi.scale()>5)throw new ServiceException("π值四舍五入后超过5位整数范围");
        var factor=BusinessDecimal.positive(value.curvedBottomFactor()==null?(java.math.BigDecimal)old.get("curved_bottom_factor"):value.curvedBottomFactor(),"弧底系数");
        jdbc.update("UPDATE metal_factory_volume_rule SET pi_value=?,curved_bottom_factor=?,version=version+1,update_by=?,update_time=NOW() WHERE factory_id=?",pi,factor,SecurityUtils.getUsername(),factory);
    }
    @Transactional(rollbackFor=Exception.class)
    public void update(com.ruoyi.metal.catalog.MetalQuoteRule value) {
        if(!SecurityUtils.isAdmin(SecurityUtils.getUserId())&&!SecurityUtils.hasPermi("metal:quote-rule:edit")) throw new ServiceException("没有报价规则修改权限",403);
        metalName(value.metalTypeId());
        jdbc.queryForList("SELECT metal_type_id FROM metal_type WHERE metal_type_id=? FOR UPDATE",value.metalTypeId());
        var rows=jdbc.queryForList("SELECT version FROM metal_type_quote_rule WHERE metal_type_id=? FOR UPDATE",value.metalTypeId());
        if((rows.isEmpty()?0:((Number)rows.get(0).get("version")).intValue())!=value.version()) throw new ServiceException("配置已被修改，请刷新后重试",409);
        if(rows.isEmpty())throw new ServiceException("请先在工厂金属资料中维护该金属的密度");
        jdbc.update("UPDATE metal_type_quote_rule SET del_flag='0',material_price=?,shortage_price=?,metal_price=?,material_fee_unit=?,shortage_fee_unit=?,version=version+1,update_by=?,update_time=NOW() WHERE metal_type_id=?",
                BusinessDecimal.round(value.materialPrice()),BusinessDecimal.round(value.shortagePrice()),BusinessDecimal.round(value.metalPrice()),value.materialFeeUnit(),value.shortageFeeUnit(),SecurityUtils.getUsername(),value.metalTypeId());
    }

    @Transactional(rollbackFor=Exception.class)
    public void remove(Long metalTypeId,Integer version) {
        if(!SecurityUtils.isAdmin(SecurityUtils.getUserId())&&!SecurityUtils.hasPermi("metal:quote-rule:edit"))throw new ServiceException("没有报价规则修改权限",403);
        if(metalTypeId==null||metalTypeId<=0||version==null||version<0)throw new ServiceException("金属类型或版本无效");
        metalName(metalTypeId);
        jdbc.queryForList("SELECT metal_type_id FROM metal_type WHERE metal_type_id=? FOR UPDATE",metalTypeId);
        var rows=jdbc.queryForList("SELECT version,del_flag FROM metal_type_quote_rule WHERE metal_type_id=? FOR UPDATE",metalTypeId);
        if(rows.isEmpty()||((Number)rows.get(0).get("version")).intValue()!=version||!"0".equals(rows.get(0).get("del_flag")))throw new ServiceException("配置已被修改或删除，请刷新后重试",409);
        jdbc.update("UPDATE metal_type_quote_rule SET del_flag='1',material_price=NULL,shortage_price=NULL,metal_price=NULL,material_fee_unit=NULL,shortage_fee_unit=NULL,version=version+1,update_by=?,update_time=NOW() WHERE metal_type_id=?",SecurityUtils.getUsername(),metalTypeId);
    }

    /**
     * 使用当前报价规则计算产品体积并返回结果。
     */
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Map<String,Object> calculate(com.ruoyi.metal.catalog.CalculationRequest input,Long factory){
        Long resolved=scope.resolveFactory(factory);
        scope.requireCatalog("metal",input.metalTypeId(),resolved);
        ProductTypes.require(input.productType());
        return calculate(input);
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Map<String, Object> calculate(com.ruoyi.metal.catalog.CalculationRequest input) {
        if(input.quantity()==null||input.quantity()<1||input.quantity()>1000000)throw new ServiceException("商品数量须为1～1000000的整数");
        if(input.processingType()==null&&(input.feeUnit()!=null||input.processingPrice()!=null||input.advanceWeight()!=null||input.metalPrice()!=null||input.lossRate()!=null))throw new ServiceException("请选择加工类型");
        if(input.processingType()!=null)processingName(input.processingType());
        if(input.metalTypeId()==null)throw new ServiceException("请选择金属类型");
        String shape=ProductTypes.require(input.productType());
        String name=metalName(input.metalTypeId());
        if(input.category()!=null&&!input.category().equals(name+shape))throw new ServiceException("金属、产品类型和原类别不一致");
        var rule=rule(input.metalTypeId());var geometryRule=volumeRuleForMetal(input.metalTypeId());
        var dimensions=ProductGeometry.normalize(shape,input.dimensions());
        var volume=ProductGeometry.volume(shape,dimensions,ProductGeometry.parameter(geometryRule,"piValue"),ProductGeometry.parameter(geometryRule,"curvedBottomFactor"));
        var weight=input.weight()==null?ProductGeometry.weight(volume,rule.get("density")):BusinessDecimal.positive(quotationWeight(input.weight(),"理论成品净重"),"理论成品净重");
        if(weight==null && input.processingType()!=null)throw new ServiceException("无法自动计算净重，请填写理论成品净重");
        var totalWeight=weight==null?null:BusinessDecimal.round(weight.multiply(BigDecimal.valueOf(input.quantity())));
        var result=new LinkedHashMap<String,Object>();
        result.put("pricingEnabled",false);result.put("metalTypeId",input.metalTypeId().toString());result.put("metalTypeName",name);result.put("productType",shape);result.put("category",name+shape);result.put("quantity",input.quantity());result.put("dimensions",dimensions);
        result.put("volume",volume==null?null:BusinessDecimal.round(volume).toPlainString());result.put("unitWeight",weight==null?null:weight.toPlainString());result.put("totalWeight",totalWeight==null?null:totalWeight.toPlainString());result.put("rule",rule);result.put("volumeRule",geometryRule);result.put("calculationVersion",2);
        if(input.processingType()!=null){
            quotationWeight(input.lossRate(),"理论损耗率");
            BigDecimal rate=new BigDecimal(input.lossRate());
            if(rate.compareTo(BigDecimal.valueOf(100))>0)throw new ServiceException("理论损耗率须为0至100%");
            var loss=BusinessDecimal.round(totalWeight.multiply(rate).movePointLeft(2));
            result.put("lossRate",rate.toPlainString());
            var basis = switch (Objects.toString(input.feeUnit(), "")) {
                case "PIECE" -> BigDecimal.valueOf(input.quantity());
                case "WEIGHT" -> totalWeight;
                default -> throw new ServiceException("请选择按件或按克");
            };
            var price = quotationWeight(input.processingPrice(), "加工单价");
            var processingAmount = BusinessDecimal.round(basis.multiply(price));
            var total = processingAmount;
            result.put("feeUnit",input.feeUnit());
            result.put("feeUnitName","PIECE".equals(input.feeUnit())?"按件":"按克");
            result.put("processingPrice",price.toPlainString());
            result.put("processingAmount",processingAmount.toPlainString());
            result.put("lossWeight",loss.toPlainString());
            result.put("processingType",input.processingType());
            result.put("processingTypeName",processingName(input.processingType()));
            result.put("pricingEnabled",true);
            if ("SHORTAGE_CUSTOM".equals(input.processingType())) {
                var advance = BusinessDecimal.positive(quotationWeight(input.advanceWeight(),"预计垫料重量"),"预计垫料重量");
                result.put("advanceWeight",advance.toPlainString());
            }
            if ("DIRECT_CUSTOM".equals(input.processingType())) {
                var metalPrice = quotationWeight(input.metalPrice(),"金属单价");
                var materialAmount = BusinessDecimal.round(totalWeight.add(loss).multiply(metalPrice));
                result.put("metalPrice",metalPrice.toPlainString());
                result.put("materialAmount",materialAmount.toPlainString());
                total = BusinessDecimal.round(total.add(materialAmount));
            }
            result.put("totalPrice",total.toPlainString());
        }
        return result;
    }

    private static String processingName(String type){
        return switch(type){case "MATERIAL_CUSTOM"->"来料定制";case "DIRECT_CUSTOM"->"直接定制";case "SHORTAGE_CUSTOM"->"欠料定制";default->throw new ServiceException("请选择有效加工类型");};
    }
    private static BigDecimal quotationWeight(String value,String label){
        if(value==null)throw new ServiceException("请输入"+label);
        if(!value.matches("[0-9]{1,14}(\\.[0-9]{1,6})?"))throw new ServiceException(label+"须为非负十进制数字，最多14位整数、6位小数");
        return BusinessDecimal.round(new BigDecimal(value));
    }
    /**
     * 获取报价所需的基础资料和规则上下文。
     */
    public Map<String,Object> context(){return context(null);}
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Map<String, Object> context(Long requested) {
        Long factory=scope.resolveFactory(requested);
        List<Map<String, Object>> products = jdbc.queryForList("SELECT CAST(product_id AS CHAR) id,product_name name,product_category category,CAST(metal_type_id AS CHAR) metalTypeId,product_type productType,calculation_version calculationVersion,specification,dimensions,CAST(theoretical_weight AS CHAR) weight FROM metal_product WHERE del_flag='0' AND factory_id=? ORDER BY product_id",factory);
        products.forEach(p -> p.put("dimensions", JSON.parseObject(p.get("dimensions").toString())));
        return Map.of("metalTypes",metals(factory),"rules",rules(null,factory),"productTypes",ProductTypes.ALL,"products",products,"calculationEnabled",true,"pricingEnabled",true,"volumeRule",volumeRule(factory),"processingTypes",List.of("MATERIAL_CUSTOM","DIRECT_CUSTOM","SHORTAGE_CUSTOM").stream().map(type->Map.of("value",type,"label",processingName(type))).toList());
    }
}
