package com.ruoyi.metal.mapper;

import java.util.List;
import com.ruoyi.metal.catalog.CustomerRecord;
import com.ruoyi.metal.catalog.MasterMapper;
import org.apache.ibatis.annotations.Param;

public interface CustomerMapper extends MasterMapper<CustomerRecord> {
    List<CustomerRecord.DebtMaterial> debtBalances(@Param("factoryId") Long factoryId,
            @Param("ids") List<Long> ids);

    boolean hasActiveReferences(@Param("factoryId") Long factoryId, @Param("id") Long id);
}
