package com.ruoyi.metal.service;

import java.util.*;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import com.ruoyi.metal.catalog.CalculationRequest;
import static org.junit.jupiter.api.Assertions.*;

class QuotationPricingTest {
    private QuoteRuleService service(){
        return new QuoteRuleService(null,FactoryCatalogTestFixtures.scope()){
            @Override public String metalName(Long id){return "铱";}
            @Override public Map<String,Object> volumeRuleForMetal(Long id){return Map.of("piValue","3.14","version",3);}
            @Override public Map<String,Object> rule(Long id){return Map.of("density","2.00");}
        };
    }
    private CalculationRequest request(String type,String unit,String price,String rate,String metal,String advance){
        return new CalculationRequest(null,Map.of("diameter","2","length","3"),10,1L,"销子",type,rate,"100",unit,price,metal,advance);
    }
    @Test void materialAndShortageBillOnlyProcessingAndKeepIndependentAdvanceWeight(){
        for(String type:List.of("MATERIAL_CUSTOM","SHORTAGE_CUSTOM")){
            String advance=type.equals("SHORTAGE_CUSTOM")?"120":null;
            for(String unit:List.of("PIECE","WEIGHT")){
                var result=service().calculate(request(type,unit,"4","5",null,advance));
                String amount=unit.equals("PIECE")?"40.00":"4000.00";
                assertEquals("1000.00",result.get("totalWeight"));assertEquals("50.00",result.get("lossWeight"));
                assertEquals(amount,result.get("processingAmount"));assertEquals(amount,result.get("totalPrice"));
                if(advance!=null)assertEquals("120.00",result.get("advanceWeight"));
                assertFalse(result.containsKey("powderWeight"));assertFalse(result.containsKey("nonPowderWeight"));
            }
        }
    }
    @Test void directCustomAddsMaterialValueForFinishedWeightAndLossRegardlessOfFeeUnit(){
        for(String unit:List.of("PIECE","WEIGHT")){
            var result=service().calculate(request("DIRECT_CUSTOM",unit,"4","5","3.50",null));
            assertEquals("3675.00",result.get("materialAmount"));
            assertEquals(unit.equals("PIECE")?"3715.00":"7675.00",result.get("totalPrice"));
        }
    }
    @Test void zeroPriceAndZeroLossAreExplicitValidValues(){
        var result=service().calculate(request("DIRECT_CUSTOM","WEIGHT","0","0","0",null));
        assertEquals("0.00",result.get("lossWeight"));assertEquals("0.00",result.get("totalPrice"));
    }
    @Test void inapplicableOrMissingFieldsRejectBeforeThePriceIsUsed(){
        for(String bad:Arrays.asList(null,"ITEM","克"))
            assertThrows(RuntimeException.class,()->service().calculate(request("MATERIAL_CUSTOM",bad,"1","5",null,null)));
        for(String bad:Arrays.asList(null,"","-1","1e4","1.0000001"))
            assertThrows(RuntimeException.class,()->service().calculate(request("MATERIAL_CUSTOM","PIECE",bad,"5",null,null)));
        assertThrows(RuntimeException.class,()->service().calculate(request("DIRECT_CUSTOM","PIECE","1","5",null,null)));
        for(String bad:Arrays.asList(null,"0","-1"))
            assertThrows(RuntimeException.class,()->service().calculate(request("SHORTAGE_CUSTOM","PIECE","1","5",null,bad)));
        for(String bad:Arrays.asList(null,"100.000001","-0.01","1e2"))
            assertThrows(RuntimeException.class,()->service().calculate(request("MATERIAL_CUSTOM","WEIGHT","1",bad,null,null)));
    }
    @Test void keepsLossRatePrecisionBeforeRoundingGrams(){
        var result=service().calculate(request("DIRECT_CUSTOM","PIECE","4","0.005123","3.50",null));
        assertEquals("0.005123",result.get("lossRate"));assertEquals("0.05",result.get("lossWeight"));
        assertEquals("3540.18",result.get("totalPrice"));
    }
    @Test void unpricedPreviewStillDerivesWeightFromVolumeAndDensity(){
        var input=new CalculationRequest(null,Map.of("volume","5.5"),3,1L,"后热器/模具");
        var result=service().calculate(input);
        assertEquals(false,result.get("pricingEnabled"));assertEquals("11.00",result.get("unitWeight"));
        assertEquals("33.00",result.get("totalWeight"));assertFalse(result.containsKey("totalPrice"));
    }
}
