package com.ruoyi.metal.service;

import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import com.ruoyi.metal.catalog.*;
import com.ruoyi.metal.mapper.ProcessMapper;
import com.ruoyi.metal.security.FactoryScope;
import com.ruoyi.common.exception.ServiceException;

/**
 * 工序业务服务，负责业务校验、数据处理和相关持久化操作。
 */
@Service
public class ProcessService extends FactoryCatalogService<ProcessRecord> {
    private final JdbcTemplate jdbc;
    private final StorageConfigurationService storage;

    public ProcessService(ProcessMapper mapper, FactoryScope scope, JdbcTemplate jdbc, StorageConfigurationService storage) {
        super(mapper, scope);
        this.jdbc = jdbc;
        this.storage = storage;
    }

    @Override
    protected void prepare(ProcessRecord form, ProcessRecord previous) {
        super.prepare(form,previous);
        if (form.getProcessType() == null && previous != null) form.setProcessType(previous.getProcessType());
        if (form.getProcessType() == null && form.getName() != null && ProcessTypeService.BUILTIN_CODES.containsKey(form.getName())) {
            var types = jdbc.queryForList("SELECT type_id FROM metal_process_type WHERE factory_id=? AND builtin_code=?",
                    Integer.class, form.getFactoryId(), ProcessTypeService.BUILTIN_CODES.get(form.getName()));
            if (types.size() != 1) throw new ServiceException("本厂内置工序规则缺失或重复，请核对后重试");
            form.setProcessType(types.get(0));
        }
        if (form.getProcessType() != null) {
            scope.requireCatalog("process-type", form.getProcessType().longValue(), form.getFactoryId());
            ProcessTypeService.requireType(jdbc, form.getProcessType());
        }
        storage.prepareCatalog("process", form);
    }

    @Override
    protected void relations(ProcessRecord form) {
        storage.writeCatalog("process", form);
    }

    @Override
    public java.util.List<ProcessRecord> list(ListQuery query) {
        query.validate();
        if (query.getProcessType() != null) scope.requireCatalog("process-type",query.getProcessType().longValue(),scope.resolveFactory(query.getFactoryId()));
        return super.list(query);
    }

    /**
     * 检查业务引用和保护规则，不满足删除条件时抛出异常。
     */
    @Override
    protected void deletable(ProcessRecord row) {
        WorkOrderReferences.process(jdbc, row.getId());
        WarehouseReferences.process(jdbc, row.getId());
        if (jdbc.queryForObject("SELECT COUNT(*) FROM metal_product_process pp JOIN metal_product p ON p.product_id=pp.product_id AND p.del_flag='0' WHERE pp.process_id=?", Integer.class, row.getId()) > 0)
            throw new ServiceException("工序被产品引用，不能删除：" + row.getName());
    }
}
