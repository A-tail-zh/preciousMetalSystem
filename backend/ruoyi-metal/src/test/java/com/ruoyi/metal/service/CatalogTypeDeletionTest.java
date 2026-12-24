package com.ruoyi.metal.service;

import java.util.List;
import java.util.Map;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.metal.security.FactoryScope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CatalogTypeDeletionTest {
    private final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    private final FactoryScope scope=FactoryCatalogTestFixtures.scope();

    @BeforeEach void allowMetalRemoval(){when(scope.isAdmin()).thenReturn(true);}

    private void ready(){
        when(jdbc.queryForList("SELECT type_id id,type_name name,builtin_code builtinCode,version FROM metal_process_type WHERE type_id=? AND factory_id=? FOR UPDATE",10L,7L))
                .thenReturn(List.of(Map.of("id",10L,"name","验收类型","version",0)));
        when(jdbc.queryForObject(anyString(),eq(Integer.class),any(Object[].class))).thenReturn(0);
        when(jdbc.update("DELETE FROM metal_process_type WHERE type_id=? AND factory_id=? AND version=?",10L,7L,0)).thenReturn(1);
    }

    @Test void unusedProcessTypeCanBeDeletedWithFactoryAndVersion(){
        ready();new ProcessTypeService(jdbc,scope).remove(10L,0,7L);
        verify(scope).lockFactories(List.of(7L));
        verify(jdbc).update("DELETE FROM metal_process_type WHERE type_id=? AND factory_id=? AND version=?",10L,7L,0);
    }

    @Test void referencedProcessTypeCannotBeDeleted(){
        ready();when(jdbc.queryForObject("SELECT COUNT(*) FROM metal_process WHERE process_type=?",Integer.class,10L)).thenReturn(1);
        assertTrue(assertThrows(ServiceException.class,()->new ProcessTypeService(jdbc,scope).remove(10L,0,7L)).getMessage().contains("已被引用"));
        verify(jdbc,never()).update(anyString(),any(Object[].class));
    }

    @Test void missingTypeIsReportedWithoutDelete(){
        assertThrows(ServiceException.class,()->new ProcessTypeService(jdbc,scope).remove(10L,0,7L));
        verify(jdbc,never()).update(anyString(),any(Object[].class));
    }

    @Test void foreignKeyRacePropagatesToControllerBoundary(){
        ready();when(jdbc.update("DELETE FROM metal_process_type WHERE type_id=? AND factory_id=? AND version=?",10L,7L,0)).thenThrow(new DataIntegrityViolationException("internal SQL"));
        assertThrows(DataIntegrityViolationException.class,()->new ProcessTypeService(jdbc,scope).remove(10L,0,7L));
    }
}
