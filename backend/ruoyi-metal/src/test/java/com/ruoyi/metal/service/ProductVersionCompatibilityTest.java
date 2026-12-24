package com.ruoyi.metal.service;
import java.math.BigDecimal;
import java.util.*;
import com.ruoyi.metal.catalog.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProductVersionCompatibilityTest {
    ProductService service(){
        var rules=mock(QuoteRuleService.class);when(rules.metalName(1L)).thenReturn("铱");
        when(rules.volumeRuleForMetal(any())).thenReturn(Map.of("piValue","3.14","curvedBottomFactor","1.03","version",0));
        when(rules.rule(1L)).thenReturn(Map.of("density","22.65"));
        return new ProductService(null,FactoryCatalogTestFixtures.scope(),FactoryCatalogTestFixtures.productTypes(mock(JdbcTemplate.class)),rules,mock(StorageConfigurationService.class));
    }
    ProductRecord product(){var r=new ProductRecord();r.setFactoryId(7L);r.setId(42L);r.setCalculationVersion(2);r.setMetalTypeId(1L);r.setProductType("环形靶材/环");r.setCategory("铱环形靶材/环");r.setDimensions(Map.of("wallThickness","1","innerDiameter","2","thickness","1"));return r;}
    @Test void newProductsUseCurrentVersionAndRetiredVersionsAreRejected(){var form=product();form.setId(null);form.setCalculationVersion(null);service().prepare(form,null);assertEquals(2,form.getCalculationVersion());form=product();form.setCalculationVersion(1);var invalid=form;assertThrows(RuntimeException.class,()->service().prepare(invalid,null));}
    @Test void newProductUsesVersionTwoAndCurrentDimensions(){var form=product();form.setId(null);service().prepare(form,null);assertEquals(new BigDecimal("9.42"),form.getVolume());assertEquals(2,form.getCalculationVersion());}
    @Test void currentProductGeometryCanBeEdited(){var old=product();var form=product();form.setDimensions(Map.of("wallThickness","1.5","innerDiameter","2","thickness","1"));service().prepare(form,old);assertEquals(new BigDecimal("16.49"),form.getVolume());}
    @Test void previewHasNoDatabaseWritesAndMatchesSave(){var dimensions=Map.of("wallThickness","0.1","innerDiameter","0.1","thickness","0.5");var r=service().preview(new ProductCalculationRequest(1L,"环形靶材/环",dimensions));assertEquals("0.03",r.get("volume"));assertEquals("0.68",r.get("weight"));var p=new ProductRecord();p.setFactoryId(7L);p.setCalculationVersion(2);p.setMetalTypeId(1L);p.setProductType("环形靶材/环");p.setDimensions(dimensions);service().prepare(p,null);assertEquals(r.get("weight"),p.getWeight().toPlainString());}
}
