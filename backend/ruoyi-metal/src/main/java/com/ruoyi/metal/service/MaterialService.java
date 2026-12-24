package com.ruoyi.metal.service;

import java.util.Objects;

import org.springframework.stereotype.Service;
import com.ruoyi.metal.catalog.*;
import com.ruoyi.metal.mapper.MaterialMapper;
import com.ruoyi.metal.security.FactoryScope;
import com.ruoyi.common.exception.ServiceException;

/**
 * 物料业务服务，负责业务校验、数据处理和相关持久化操作。
 */
@Service
public class MaterialService extends FactoryCatalogService<MaterialRecord> {
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    private final StorageConfigurationService storage;

    public MaterialService(MaterialMapper mapper, FactoryScope scope, org.springframework.jdbc.core.JdbcTemplate jdbc, StorageConfigurationService storage) {
        super(mapper, scope);
        this.jdbc = jdbc;
        this.storage = storage;
    }

    @Override
    protected void relations(MaterialRecord row) {
        storage.writeCatalog("material", row);
        if (row.getDensity() == null) {
            return;
        }
        saveDensity(jdbc,row.getMetalTypeId(),row.getFactoryId(),row.getDensity(),row.getDensityVersion());
    }

    static void saveDensity(org.springframework.jdbc.core.JdbcTemplate jdbc, Long metalId, Long factoryId,
                            java.math.BigDecimal value, Integer expectedVersion) {
        var density = BusinessDecimal.positive(value,"金属密度");
        jdbc.queryForList("SELECT metal_type_id FROM metal_type WHERE metal_type_id=? FOR UPDATE", metalId);
        var rules = jdbc.queryForList("SELECT version,density,del_flag FROM metal_type_quote_rule WHERE metal_type_id=? FOR UPDATE", metalId);
        int version = rules.isEmpty() ? 0 : ((Number) rules.get(0).get("version")).intValue();
        if (!Objects.equals(expectedVersion, version)) {
            throw new ServiceException("金属密度配置已被修改，请刷新后重试",409);
        }
        if (!rules.isEmpty() && !"2".equals(rules.get(0).get("del_flag"))
                && density.compareTo((java.math.BigDecimal)rules.get(0).get("density")) == 0) {
            return;
        }
        String actor = com.ruoyi.common.utils.SecurityUtils.getUsername();
        if (rules.isEmpty()) {
            int saved = jdbc.update("INSERT INTO metal_type_quote_rule(metal_type_id,density,pi_value,version,del_flag,update_by) SELECT ?,?,pi_value,1,'1',? FROM metal_factory_volume_rule WHERE factory_id=?", metalId,density,actor,factoryId);
            if (saved != 1) {
                throw new ServiceException("工厂体积计算参数缺失");
            }
        } else {
            jdbc.update("UPDATE metal_type_quote_rule SET density=?,del_flag=IF(del_flag='2','1',del_flag),version=version+1,update_by=?,update_time=NOW() WHERE metal_type_id=?", density,actor,metalId);
        }
    }

    @Override
    protected void hydrate(java.util.List<MaterialRecord> rows) {
        if (rows.size() == 1 && rows.get(0).getFactoryId() != null) {
            var row = rows.get(0);
            row.setStorageConfiguration(storage.catalogDetail("material", row.getId(), row.getFactoryId()));
        }
    }

    /**
     * 检查业务引用和保护规则，不满足删除条件时抛出异常。
     */
    @Override
    protected void deletable(MaterialRecord row) {
        WarehouseReferences.material(jdbc, row.getId());
    }

    /**
     * 保存前校验业务数据，并准备需要持久化的字段。
     */
    @Override
    protected void prepare(MaterialRecord row, MaterialRecord old) {
        super.prepare(row,old);
        scope.requireCatalog("metal",row.getMetalTypeId(),row.getFactoryId());
        if (row.getMetalTypeId() == null || row.getMetalTypeId() <= 0
                || jdbc.queryForList("SELECT metal_type_id FROM metal_type WHERE metal_type_id=?", row.getMetalTypeId()).isEmpty())
            throw new ServiceException("请选择有效金属类型");
        if (old != null && !Objects.equals(old.getMetalTypeId(), row.getMetalTypeId())
                && WarehouseReferences.materialReferenced(jdbc, old.getId()))
            throw new ServiceException("物料已有库存、仓储或原料工单引用，不能修改金属类型，请另建物料");
        if (row.getStorageConfiguration() == null && old == null)
            throw new ServiceException("请选择材料形态和计量方式", 400);
        storage.prepareCatalog("material", row);
    }
}
