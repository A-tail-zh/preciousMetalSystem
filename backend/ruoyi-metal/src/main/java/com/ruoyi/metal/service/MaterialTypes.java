package com.ruoyi.metal.service;

import java.util.Set;
import com.ruoyi.common.exception.ServiceException;

public final class MaterialTypes {
    private MaterialTypes() {}

    public static String require(String value) {
        if(value==null)throw new ServiceException("请选择物料类型");
        if(!Set.of("粉料","块料","旧料").contains(value))throw new ServiceException("物料类型无效");
        return value;
    }

    public static void requireProduction(Long metalTypeId) {
        if (!Long.valueOf(1).equals(metalTypeId))
            throw new ServiceException("其他金属物料暂不能用于生产领料或加工余料回收");
    }
}
