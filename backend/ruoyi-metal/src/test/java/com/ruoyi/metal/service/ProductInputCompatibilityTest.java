package com.ruoyi.metal.service;
import com.ruoyi.metal.catalog.*;import com.ruoyi.metal.mapper.ProductMapper;import com.ruoyi.metal.security.FactoryScope;import org.springframework.jdbc.core.JdbcTemplate;
import org.junit.jupiter.api.Test;import java.util.*;import java.math.BigDecimal;import static org.junit.jupiter.api.Assertions.*;import static org.mockito.Mockito.*;
class ProductInputCompatibilityTest {
 private ProductRecord product(String diameter,String length){var p=new ProductRecord();p.setFactoryId(7L);p.setCategory("铱杆实心");p.setDimensions(Map.of("diameter",diameter,"length",length));return p;}
 private ProductService service(){var rules=mock(QuoteRuleService.class);var rule=new QuoteRule();rule.setPiValue(new BigDecimal("3.14"));when(rules.get()).thenReturn(rule);when(rules.metalName(any())).thenReturn("铱");when(rules.pi(any())).thenReturn(rule.getPiValue());return new ProductService(mock(ProductMapper.class),FactoryCatalogTestFixtures.scope(),FactoryCatalogTestFixtures.productTypes(mock(JdbcTemplate.class)),rules,mock(StorageConfigurationService.class));}
 @Test void newScientificDimensionsAreRejected(){assertThrows(RuntimeException.class,()->service().prepare(product("1e1","20"),null));}
 @Test void unchangedLegacyFormatIsRejected(){assertThrows(com.ruoyi.common.exception.ServiceException.class,()->service().prepare(product("1e1","20"),product("1e1","20")));}
 @Test void changedLegacyFormatIsValidatedAgain(){assertThrows(RuntimeException.class,()->service().prepare(product("2e1","20"),product("1e1","20")));}
 @Test void unsafeUnchangedValuesAreNeverGrandfathered(){assertThrows(RuntimeException.class,()->service().prepare(product("0","20"),product("0","20")));}
}
