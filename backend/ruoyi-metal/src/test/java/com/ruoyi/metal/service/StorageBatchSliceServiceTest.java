package com.ruoyi.metal.service;

import java.math.BigDecimal;
import java.util.*;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.metal.security.FactoryScope;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class StorageBatchSliceServiceTest {
    @Test void multiplePartitionsNeverChooseAnImplicitSource(){
        var jdbc=mock(JdbcTemplate.class);
        when(jdbc.queryForList(startsWith("SELECT * FROM metal_storage_batch_slice"),eq(1L),eq(2L))).thenReturn(List.of(Map.of("id",3L),Map.of("id",4L)));
        assertThrows(ServiceException.class,()->new StorageBatchSliceService(jdbc,mock(FactoryScope.class)).resolve(1,2,Map.of(),false));
        verify(jdbc,never()).update(anyString(),any(Object[].class));
    }
    @Test void explicitPartitionChecksStockVersionAndProductionIdentity(){
        var jdbc=mock(JdbcTemplate.class);
        when(jdbc.queryForList(startsWith("SELECT * FROM metal_storage_batch_slice"),eq(1L),eq(2L),eq(3L))).thenReturn(List.of(Map.of("id",3L,"stock_id",2L,"batch_id",4L,"version",5)));
        var slices=new StorageBatchSliceService(jdbc,mock(FactoryScope.class));
        assertThrows(ServiceException.class,()->slices.resolve(1,2,Map.of("stockSliceId",3,"sliceVersion",4),true));
        assertThrows(ServiceException.class,()->slices.resolve(1,2,Map.of("stockSliceId",3,"sliceVersion",5,"sourceBatchId",8),true));
        verify(jdbc,never()).update(anyString(),any(Object[].class));
    }
    @Test void inheritedIssueUsesConfirmedAllocations() {
        var jdbc=mock(JdbcTemplate.class);
        when(jdbc.queryForList(startsWith("SELECT s.source_kind,a.weight"),eq(1L),eq(9L)))
            .thenReturn(List.of(Map.of("source_kind","CUSTOMER","weight","20"),Map.of("source_kind","FACTORY","weight","30")));
        assertEquals(List.of(new BigDecimal("20.00"),new BigDecimal("30.00")),new ProductionBatchMaterialService(jdbc).issueComposition(1L,9L,new BigDecimal("50.00")));
    }
    @Test void fixedOutputCannotBeRetroactivelyReassignedAfterReturningItsConsumedSource(){
        var jdbc=mock(JdbcTemplate.class);
        when(jdbc.queryForList(startsWith("SELECT * FROM metal_production_material_source WHERE execution_id"),eq(1L)))
            .thenReturn(List.of(Map.of("id",2L,"source_kind","CUSTOMER","initial_weight","40"), Map.of("id",3L,"source_kind","FACTORY","initial_weight","60")));
        when(jdbc.queryForList(startsWith("SELECT a.weight"),eq(3L))).thenReturn(List.of(Map.of("weight","50")));
        when(jdbc.queryForList(startsWith("SELECT id,weight,customer_weight,factory_weight FROM metal_production_execution_event"),eq(1L))).thenReturn(List.of(Map.of("id",4L,"weight","30.00","customer_weight","12.00","factory_weight","18.00")));
        var error=assertThrows(ServiceException.class,()->new ProductionSourceBalances(jdbc).loss(1,new BigDecimal("20")));
        assertTrue(error.getMessage().contains("不能改写已确认产出来源"));
    }
}
