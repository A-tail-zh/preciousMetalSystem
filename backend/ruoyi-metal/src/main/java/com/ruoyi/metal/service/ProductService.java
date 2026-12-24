package com.ruoyi.metal.service;

import java.util.*;
import java.math.BigDecimal;

import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import com.ruoyi.metal.catalog.*;
import com.ruoyi.metal.mapper.ProductMapper;
import com.ruoyi.metal.security.FactoryScope;
import com.ruoyi.common.exception.ServiceException;

/**
 * 产品业务服务，负责业务校验、数据处理和相关持久化操作。
 */
@Service
public class ProductService extends FactoryCatalogService<ProductRecord> {
    private final JdbcTemplate jdbc;
    private final QuoteRuleService quoteRules;
    private final StorageConfigurationService storage;
    public static final Map<String, List<String>> DIMENSIONS = Map.of(
            "铱坩埚弧底", List.of("innerDiameter", "innerHeight", "wallThickness", "bottomThickness", "rHeight"),
            "铱坩埚平底", List.of("innerDiameter", "innerHeight", "wallThickness", "bottomThickness"),
            "铱坩埚梯形", List.of("innerDiameter", "innerHeight", "wallThickness", "bottomThickness"),
            "铱环", List.of("outerDiameter", "innerDiameter", "height"), "铱杆实心", List.of("diameter", "length"),
            "铱杆空心", List.of("outerDiameter", "innerDiameter", "length"));

    public ProductService(ProductMapper mapper, FactoryScope scope, JdbcTemplate jdbc, QuoteRuleService quoteRules, StorageConfigurationService storage) {
        super(mapper, scope);
        this.jdbc = jdbc;
        this.quoteRules = quoteRules;
        this.storage = storage;
    }

    /**
     * 保存前校验业务数据，并准备需要持久化的字段。
     */
    @Override
    protected void prepare(ProductRecord row, ProductRecord old) {
        super.prepare(row,old);
        if (row.getLineId() != null) {
            if (old != null) throw new ServiceException("请在产线管理中维护已有产品关联");
            int changed = jdbc.update("UPDATE metal_production_line SET version=version+1 WHERE production_line_id=? AND factory_id=?", row.getLineId(), row.getFactoryId());
            if (changed != 1) throw new ServiceException("产线不存在或不属于当前工厂");
        }
        if(old==null){if(row.getCalculationVersion()!=null&&row.getCalculationVersion()!=2)throw new ServiceException("产品计算版本无效");}
        else if(version(old)!=2||row.getCalculationVersion()!=null&&row.getCalculationVersion()!=2)throw new ServiceException("产品计算版本无效");
        row.setCalculationVersion(2);
        if(row.getMetalTypeId()==null)throw new ServiceException("请选择金属类型");
        ProductTypes.require(row.getProductType());
        String metalName=quoteRules.metalName(row.getMetalTypeId());
        scope.requireCatalog("metal",row.getMetalTypeId(),row.getFactoryId());
        String category=metalName+row.getProductType();
        if(row.getCategory()!=null&&!row.getCategory().equals(category))throw new ServiceException("金属、产品类型和原类别不一致");
        row.setMetalTypeName(metalName);row.setCategory(category);
        boolean sameIdentity=old!=null&&Objects.equals(old.getCategory(),category);
        if(old!=null&&!sameIdentity){WorkOrderReferences.product(jdbc,old.getId());WarehouseReferences.product(jdbc,old.getId());}
        row.setDimensions(ProductGeometry.normalize(row.getProductType(),row.getDimensions()));
        boolean sameDimensions=sameIdentity&&Objects.equals(old.getDimensions(),row.getDimensions());
        var rule=quoteRules.volumeRuleForMetal(row.getMetalTypeId());
        BigDecimal volume=sameDimensions&&old.getVolume()!=null&&!List.of("实心杆","销子").contains(row.getProductType())?old.getVolume():ProductGeometry.volume(row.getProductType(),row.getDimensions(),ProductGeometry.parameter(rule,"piValue"),ProductGeometry.parameter(rule,"curvedBottomFactor"));
        row.setVolume(BusinessDecimal.round(volume));
        BigDecimal weight=row.getWeight()==null?ProductGeometry.weight(volume,quoteRules.rule(row.getMetalTypeId()).get("density")):BusinessDecimal.positive(row.getWeight(),"理论成品净重");
        if(weight==null)throw new ServiceException("无法自动计算净重，请填写理论成品净重");
        row.setWeight(weight);
        row.setSpecification(specification(row));
        row.setPurity(BusinessDecimal.changed(row.getPurity(),old==null?null:old.getPurity()));
        if(row.getProcesses()!=null)for(var step:row.getProcesses()){
            if(!"PERCENT".equals(step.getLossUnit()))throw new ServiceException("合同约定加工损耗单位无效");
            if(step.getLoss()==null||step.getLoss().signum()<0||step.getLoss().compareTo(BigDecimal.valueOf(100))>0)throw new ServiceException("合同约定加工损耗须为0至100%");
            if(step.getLoss().stripTrailingZeros().scale()>6)throw new ServiceException("合同约定加工损耗百分比最多6位小数");
        }
        if (row.getProcesses() == null || row.getProcesses().size() > 100)
            throw new ServiceException("工序配置无效，最多100道工序");
        syncProcessModes(row);
        List<Long> ids = row.getProcesses().stream().map(ProductStep::getProcessId).toList();
        if (new HashSet<>(ids).size() != ids.size()) throw new ServiceException("同一工序不能重复选择");
        for (Long id : ids.stream().sorted().toList()) {
            scope.requireCatalog("process",id,row.getFactoryId());
            if (jdbc.queryForList("SELECT process_id FROM metal_process WHERE process_id=? AND del_flag='0' FOR UPDATE", id).isEmpty())
                throw new ServiceException("工序不存在或已删除");
        }
        if (!ids.isEmpty()) {
            String marks=String.join(",",Collections.nCopies(ids.size(),"?"));
            var types=new HashMap<Long,String>();
            for(var process:jdbc.queryForList("SELECT p.process_id,COALESCE(t.type_name,p.process_name) type_name FROM metal_process p LEFT JOIN metal_process_type t ON t.type_id=p.process_type AND t.factory_id=p.factory_id WHERE (p.process_type IS NULL OR t.type_id IS NOT NULL) AND p.process_id IN ("+marks+")",ids.toArray()))
                types.put(((Number)process.get("process_id")).longValue(),Objects.toString(process.get("type_name"),""));
            if(types.size()!=ids.size())throw new ServiceException("工序类型不存在，请重新选择有效工序");
            ProcessingPolicy.route("PRODUCTION",ids.stream().map(types::get).toList(),row.getProcesses().stream().map(ProductStep::getMeasurementMode).toList());
        }
        if(storage!=null)storage.prepareCatalog("product", row);
    }

    @SuppressWarnings("unchecked")
    private void syncProcessModes(ProductRecord row) {
        if (row.getStorageConfiguration() == null || row.getProcesses() == null) return;
        Object raw = row.getStorageConfiguration().get("steps");
        if (!(raw instanceof List<?> steps) || steps.size() != row.getProcesses().size()) return;
        for (int i = 0; i < steps.size(); i++) {
            if (!(steps.get(i) instanceof Map<?, ?> step)) continue;
            Object mode = step.get("measurementMode");
            if (mode != null) row.getProcesses().get(i).setMeasurementMode(mode.toString());
        }
    }

    /**
     * 规格由当前类别的全部尺寸生成，单位与尺寸录入一致（cm）。
     */
    public static int version(ProductRecord row){if(row.getCalculationVersion()==null||row.getCalculationVersion()!=2)throw new ServiceException("产品计算版本缺失或无效");return 2;}

    @org.springframework.transaction.annotation.Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Map<String,Object> preview(ProductCalculationRequest input,Long factory){
        scope.requireCatalog("metal",input.metalTypeId(),scope.resolveFactory(factory));return preview(input);
    }
    @org.springframework.transaction.annotation.Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Map<String,Object> preview(ProductCalculationRequest input){
        quoteRules.metalName(input.metalTypeId());
        var dimensions=ProductGeometry.normalize(input.productType(),input.dimensions());
        var rule=quoteRules.volumeRuleForMetal(input.metalTypeId());
        var volume=ProductGeometry.volume(input.productType(),dimensions,ProductGeometry.parameter(rule,"piValue"),ProductGeometry.parameter(rule,"curvedBottomFactor"));
        var weight=ProductGeometry.weight(volume,quoteRules.rule(input.metalTypeId()).get("density"));
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("volume",volume==null?null:BusinessDecimal.round(volume).toPlainString());result.put("weight",weight==null?null:weight.toPlainString());
        result.put("dimensions",dimensions);result.put("volumeRule",rule);result.put("calculationVersion",2);
        return result;
    }

    static String specification(ProductRecord row) {
        return ProductGeometry.specification(row.getProductType(),row.getDimensions());
    }

    /**
     * 保存主记录的关联关系。
     */
    @Override
    protected void relations(ProductRecord row) {
        if (row.getLineId() != null)
            jdbc.update("INSERT INTO metal_line_product(production_line_id,product_id) VALUES(?,?)", row.getLineId(), row.getId());
        jdbc.update("DELETE FROM metal_product_process WHERE product_id=?", row.getId());
        int order = 0;
        for (ProductStep step : row.getProcesses())
            jdbc.update("INSERT INTO metal_product_process(product_id,process_id,sequence_no,theoretical_loss,measurement_mode,loss_unit) VALUES(?,?,?,?,?,?)", row.getId(), step.getProcessId(), ++order, step.getLoss(),step.getMeasurementMode(),step.getLossUnit());
        if(storage!=null)storage.writeCatalog("product", row);
    }

    /**
     * 为查询结果批量补充关联资料。
     */
    @Override
    protected void hydrate(List<ProductRecord> rows) {
        if (rows.isEmpty()) return;
        // 读取保存时的规格，避免用新尺寸模板重解释既有产品。
        Map<Long, ProductRecord> indexed = new HashMap<>();
        rows.forEach(r -> {
            r.setProcesses(new ArrayList<>());
            indexed.put(r.getId(), r);
        });
        String placeholders = String.join(",", Collections.nCopies(rows.size(), "?"));
        jdbc.query("SELECT pp.product_id,pp.process_id,pp.theoretical_loss,pp.measurement_mode,pp.loss_unit,p.process_name FROM metal_product_process pp JOIN metal_process p ON p.process_id=pp.process_id WHERE pp.product_id IN (" + placeholders + ") ORDER BY pp.product_id,pp.sequence_no", (org.springframework.jdbc.core.RowCallbackHandler) r -> {
            ProductStep s = new ProductStep();
            s.setProcessId(r.getLong("process_id"));
            s.setLoss(r.getBigDecimal("theoretical_loss"));
            s.setLossUnit(r.getString("loss_unit"));
            s.setMeasurementMode(r.getString("measurement_mode"));
            s.setProcessName(r.getString("process_name"));
            indexed.get(r.getLong("product_id")).getProcesses().add(s);
        }, rows.stream().map(ProductRecord::getId).toArray());
        if (rows.size() == 1) {
            ProductRecord row = rows.get(0);
            row.setLineNames(jdbc.queryForList("SELECT l.production_line_name FROM metal_line_product lp JOIN metal_production_line l ON l.production_line_id=lp.production_line_id WHERE lp.product_id=? AND l.factory_id=? ORDER BY l.production_line_id", String.class, row.getId(), row.getFactoryId()));
            if (storage!=null && row.getFactoryId() != null) row.setStorageConfiguration(storage.catalogDetail("product", row.getId(), row.getFactoryId()));
        }
    }

    /**
     * 检查业务引用和保护规则，不满足删除条件时抛出异常。
     */
    @Override
    protected void deletable(ProductRecord row) {
        WorkOrderReferences.product(jdbc, row.getId());
        WarehouseReferences.product(jdbc, row.getId());
        if (jdbc.queryForObject("SELECT COUNT(*) FROM metal_line_product WHERE product_id=?", Integer.class, row.getId()) > 0)
            throw new ServiceException("产品被产线引用，不能删除：" + row.getName());
    }
}
