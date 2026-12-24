package com.ruoyi.metal.service;

import java.util.Map;
import com.alibaba.fastjson2.JSON;
import org.springframework.jdbc.core.JdbcTemplate;

/** Resolves measurement policy versions from the saved product snapshot. */
final class MeasurementPolicy {
    static final int VERSION = 2;
    static final int CONFIGURABLE_VERSION = 3;
    private MeasurementPolicy() {}

    static boolean current(Map<String, ?> snapshot) {
        Object value = snapshot.get("measurementPolicyVersion");
        return value != null && Integer.parseInt(value.toString()) >= VERSION;
    }

    static boolean current(JdbcTemplate jdbc, Map<String, ?> target) {
        return current(snapshot(jdbc,target));
    }

    static boolean configurable(Map<String, ?> snapshot) {
        Object value=snapshot.get("measurementPolicyVersion");
        return value!=null&&Integer.parseInt(value.toString())>=CONFIGURABLE_VERSION;
    }

    static boolean configurable(JdbcTemplate jdbc, Map<String, ?> target) {
        return configurable(snapshot(jdbc,target));
    }

    private static Map<String, ?> snapshot(JdbcTemplate jdbc, Map<String, ?> target) {
        Object saved = target.get("material_snapshot");
        if (saved == null) {
            saved = target.get("product_snapshot");
        }
        if (saved == null && target.get("item_id") != null)
            saved = jdbc.queryForObject("SELECT CAST(COALESCE(material_snapshot,product_snapshot) AS CHAR) FROM metal_work_order_item WHERE item_id=?", String.class, target.get("item_id"));
        if (saved instanceof Map<?, ?> snapshot)
            return (Map<String, ?>) snapshot;
        if(saved==null)throw new com.ruoyi.common.exception.ServiceException("生产工单产品快照缺失");
        return JSON.parseObject(saved.toString());
    }
}
