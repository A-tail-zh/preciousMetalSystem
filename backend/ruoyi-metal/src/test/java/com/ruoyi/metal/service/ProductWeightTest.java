package com.ruoyi.metal.service;

import java.math.BigDecimal;
import java.util.Map;
import com.ruoyi.metal.catalog.ProductRecord;
import com.ruoyi.metal.mapper.ProductMapper;
import com.ruoyi.metal.security.FactoryScope;
import org.springframework.jdbc.core.JdbcTemplate;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProductWeightTest {
    private ProductService service(String density) {
        var rules=mock(QuoteRuleService.class);
        when(rules.metalName(any())).thenReturn("铱");
        when(rules.pi(any())).thenReturn(new BigDecimal("3.14"));when(rules.volumeRuleForMetal(any())).thenReturn(Map.of("piValue","3.14","curvedBottomFactor","1.03"));
        when(rules.rule(any())).thenReturn(density==null?Map.of():Map.of("density",density));
        return new ProductService(mock(ProductMapper.class),FactoryCatalogTestFixtures.scope(),FactoryCatalogTestFixtures.productTypes(mock(JdbcTemplate.class)),rules,mock(StorageConfigurationService.class));
    }
    private ProductRecord product() {
        var row=new ProductRecord();row.setFactoryId(7L);row.setCategory("铱环形靶材/环");row.setProductType("环形靶材/环");row.setMetalTypeId(1L);row.setCalculationVersion(2);
        row.setDimensions(Map.of("wallThickness","0.1","innerDiameter","0.1","thickness","0.5"));
        return row;
    }
    @Test void usesRoundedVolumeWhenCallerDoesNotEnterWeight() {
        var row=product();service("22.65").prepare(row,null);
        assertEquals(new BigDecimal("0.03"),row.getVolume());
        assertEquals(new BigDecimal("0.68"),row.getWeight());
    }
    @Test void densityIsSpecificToSelectedMetalRule() {
        var row=product();service("21.45").prepare(row,null);
        assertEquals(new BigDecimal("0.64"),row.getWeight());
    }
    @Test void missingDensityAndMissingManualWeightRequireAWeight() {
        var row=product();assertThrows(com.ruoyi.common.exception.ServiceException.class,()->service(null).prepare(row,null));
    }
    @Test void savesExplicitUnitWeightEvenWithoutConfiguredDensity() {
        var row=product();row.setWeight(new BigDecimal("999.00"));
        service(null).prepare(row,null);
        assertEquals(new BigDecimal("999.00"),row.getWeight());
    }
    @Test void savesEditedWeightAndRecalculatesWhenDimensionsChangeAndOverrideIsCleared() {
        var old=product();service("22.65").prepare(old,null);
        var edited=product();edited.setWeight(new BigDecimal("1.50"));service("22.65").prepare(edited,old);
        assertEquals(new BigDecimal("1.50"),edited.getWeight());
        var resized=product();resized.setDimensions(Map.of("wallThickness","0.2","innerDiameter","0.1","thickness","0.5"));
        service("22.65").prepare(resized,edited);
        assertEquals(new BigDecimal("2.04"),resized.getWeight());
    }
    @Test void calculatedWeightCannotOverflowStorage() {
        assertThrows(RuntimeException.class,()->service("99999999999999").prepare(productWithLargeVolume(),null));
    }
    private ProductRecord productWithLargeVolume() {
        var row=product();row.setDimensions(Map.of("wallThickness","1","innerDiameter","1","thickness","1"));return row;
    }
}
