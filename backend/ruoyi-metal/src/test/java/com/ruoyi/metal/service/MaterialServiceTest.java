package com.ruoyi.metal.service;

import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.metal.catalog.MaterialRecord;
import com.ruoyi.metal.mapper.MaterialMapper;
import com.ruoyi.metal.security.FactoryScope;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import jakarta.validation.Validation;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MaterialServiceTest {
    JdbcTemplate jdbc;
    MaterialService service;

    @BeforeEach void setup() {
        jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(contains("FROM metal_type WHERE"), any(Object[].class)))
                .thenReturn(List.of(Map.of("metal_type_id", 1L)));
        service = new MaterialService(mock(MaterialMapper.class), FactoryCatalogTestFixtures.scope(), jdbc, mock(StorageConfigurationService.class));
    }

    MaterialRecord material(String name, Long metal) {
        var row = new MaterialRecord();
        row.setFactoryId(7L);
        row.setStorageConfiguration(Map.of("form","UNTREATED","measurementMode","WEIGHT"));
        row.setId(10L); row.setName(name); row.setMetalTypeId(metal);
        return row;
    }

    @ParameterizedTest @ValueSource(strings={"铱粉","铱块","旧铱杆","旧铱坩埚","自定义物料名"})
    void freelyEnteredNameNeedsNoTypeDirectory(String name) {
        var row=material(name,1L);
        service.prepare(row,null);
        assertEquals(name,row.getName());
        verify(jdbc,never()).queryForList(contains("metal_material_type"),eq(String.class),any(Object[].class));
    }

    @Test void materialRequiresAValidMetal() {
        for (Long metal : new Long[]{null, 0L, -1L})
            assertThrows(ServiceException.class, () -> service.prepare(material("粉料", metal), null));
        when(jdbc.queryForList(contains("FROM metal_type WHERE"), any(Object[].class))).thenReturn(List.of());
        assertThrows(ServiceException.class, () -> service.prepare(material("粉料", 99L), null));
    }

    @Test void materialNameMustBeNonBlankAndAtMost100Characters() {
        try(var factory=Validation.buildDefaultValidatorFactory()){
            var validator=factory.getValidator();
            for(String name:java.util.Arrays.asList(null,"  ","料".repeat(101)))
                assertFalse(validator.validateProperty(material(name,1L),"name").isEmpty());
            assertTrue(validator.validateProperty(material("料".repeat(100),1L),"name").isEmpty());
        }
    }

    @Test void unreferencedClassificationCanChange() {
        assertDoesNotThrow(() -> service.prepare(material("块料", 2L), material("粉料", 1L)));
    }

    @Test void inventoryIncludingArchivedOrZeroBalanceLocksClassification() {
        when(jdbc.queryForList(contains("FROM metal_inventory"), any(Object[].class)))
                .thenReturn(List.of(Map.of("inventory_id", 20L)));
        assertDoesNotThrow(() -> service.prepare(material("更正物料名称", 1L), material("原物料名称", 1L)));
        assertThrows(ServiceException.class, () -> service.prepare(material("粉料", 2L), material("粉料", 1L)));
        assertDoesNotThrow(() -> service.prepare(material("粉料", 1L), material("粉料", 1L)));
    }

    @Test void historicalWarehouseLinesAlsoLockClassificationAndDeletion() {
        when(jdbc.queryForList(contains("FROM metal_warehouse_order_line"), any(Object[].class)))
                .thenReturn(List.of(Map.of("line_id", 30L)));
        assertThrows(ServiceException.class, () -> service.prepare(material("旧料", 2L), material("旧料", 1L)));
        assertThrows(ServiceException.class, () -> service.deletable(material("粉料", 1L)));
    }

    @Test void unchangedLegacyRecordKeepsItsStoredTypeAndAllowsRenaming() {
        var old=material("原名称",1L);
        old.setMaterialType("历史目录名称");
        var row=material("更正名称",1L);
        service.prepare(row,old);
        assertEquals("更正名称",row.getName());
        assertEquals("历史目录名称",old.getMaterialType());
        verify(jdbc,never()).queryForList(contains("metal_material_type"),eq(String.class),any(Object[].class));
    }
    @Test void onlyIridiumCanEnterProduction() {
        assertDoesNotThrow(() -> MaterialTypes.requireProduction(1L));
        assertThrows(ServiceException.class, () -> MaterialTypes.requireProduction(2L));
        assertThrows(ServiceException.class, () -> MaterialTypes.requireProduction(null));
    }
}
