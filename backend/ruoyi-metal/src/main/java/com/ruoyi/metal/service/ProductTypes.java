package com.ruoyi.metal.service;

import java.util.List;
import com.ruoyi.common.exception.ServiceException;

/** Stable shape identity is independent of the metal name. */
public final class ProductTypes {
    public static final List<String> ALL = List.of("平底坩埚", "梯形坩埚", "弧底坩埚", "方形坩埚", "实心杆", "空心管", "圆形靶材", "方形靶材/方形盖", "环形靶材/环", "销子", "后热器/模具");
    private ProductTypes() {}
    public static String require(String type) {
        if (!ALL.contains(type == null ? "" : type)) throw new ServiceException("请选择有效产品类型",400);
        return type;
    }
}
