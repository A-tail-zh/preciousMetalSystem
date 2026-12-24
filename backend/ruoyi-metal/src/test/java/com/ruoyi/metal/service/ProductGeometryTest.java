package com.ruoyi.metal.service;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProductGeometryTest {
    static final Map<String,String> FLAT=Map.of("innerDiameter","2","wallThickness","0.5","innerHeight","3","bottomThickness","1");
    static final Map<String,String> TAPER=Map.of("upperInnerDiameter","4","upperWallThickness","0.5","upperInnerHeight","3","lowerInnerDiameter","2","lowerWallThickness","0.4","lowerInnerHeight","1","bottomThickness","1");
    static BigDecimal volume(String type,Map<String,String> d){return ProductGeometry.volume(type,ProductGeometry.normalize(type,d),new BigDecimal("3.14"),new BigDecimal("1.03"));}
    @Test void calculatedAndEnteredVolumesMatchIndependentExamples(){
        assertEquals("18.84",volume("平底坩埚",FLAT).toPlainString());
        assertEquals("9.42",volume("环形靶材/环",Map.of("innerDiameter","2","wallThickness","1","thickness","1")).toPlainString());
        assertEquals("40.00",volume("方形坩埚",Map.of("bottomThickness","1","wallThickness","1","innerLength","2","innerWidth","2","innerHeight","2")).toPlainString());
        assertEquals("60.00",volume("方形靶材/方形盖",Map.of("length","5","width","4","thickness","3")).toPlainString());
        assertEquals("15.56",volume("后热器/模具",Map.of("volume","15.555")).toPlainString());
    }
    @Test void migratedRingRetainsHalfHundredthWallAcrossNormalization() {
        var d=ProductGeometry.normalize("环形靶材/环",Map.of("innerDiameter","56.00","outerDiameter","56.01","wallThickness","0.005000","thickness","1"));
        assertEquals("0.005",d.get("wallThickness"));
        assertEquals("56.01",d.get("outerDiameter"));
        assertEquals(d,ProductGeometry.normalize("环形靶材/环",d));
        assertEquals("0.88",volume("环形靶材/环",d).toPlainString());
    }
    @Test void existingUniformRodUsesWholeLengthWithoutInventingSegments(){
        var d=Map.of("diameter","5","length","15");
        assertEquals(0,new BigDecimal("294.375").compareTo(volume("实心杆",d)));
        assertEquals("直径5cm；长度15cm",ProductGeometry.specification("实心杆",d));
    }
    @Test void retainsPriorRodAndTargetPricingFormulas(){
        assertEquals(0,new BigDecimal("18.055").compareTo(volume("实心杆",Map.of("coldDiameter","1","coldLength","2","middleDiameter","2","middleLength","3","hotDiameter","3","hotLength","1"))));
        assertEquals("15.70",volume("空心管",Map.of("innerDiameter","2","wallThickness","0.5","length","2")).toPlainString());
        assertEquals("25.12",volume("圆形靶材",Map.of("diameter","4","thickness","2")).toPlainString());
    }
    @Test void curvedCrucibleUsesInnerDepthAndBottomThicknessWithFactoryFactor(){
        var d=new HashMap<>(Map.of("innerDiameter","10","wallThickness","1","straightHeight","8","rHeight","2","height","11"));
        assertEquals("472.19",volume("弧底坩埚",d).toPlainString());
        d.put("height","10");
        assertThrows(com.ruoyi.common.exception.ServiceException.class,()->volume("弧底坩埚",d));
    }
    @Test void pinAndUniformRodUseFullVolumeBeforeRoundingWeight(){
        for(String type:List.of("销子","实心杆")){
            var dimensions=ProductGeometry.normalize(type,Map.of("diameter","5","length","15"));
            var volume=ProductGeometry.volume(type,dimensions,null,null);
            assertEquals("5887.50",ProductGeometry.weight(volume,"20").toPlainString());
        }
    }
    @Test void taperAngleUsesVerticalHeightAndIgnoresSubmittedAngle(){
        var d=new HashMap<>(TAPER);
        d.put("upperInnerDiameter","14.50");d.put("lowerInnerDiameter","11.73");d.put("lowerInnerHeight","6.00");
        d.put("angle","60");
        d.put("upperInnerHeight","7");d.put("upperWallThickness","0.2");d.put("lowerWallThickness","0.2");d.put("bottomThickness","0.22");
        assertEquals("140.20",volume("梯形坩埚",d).toPlainString());
        assertEquals("140.27",ProductGeometry.volume("梯形坩埚",ProductGeometry.normalize("梯形坩埚",d),BigDecimal.valueOf(Math.PI),null).toPlainString());
        assertEquals("13.00",ProductGeometry.normalize("梯形坩埚",d).get("angle"));
        d.put("lowerInnerDiameter","14.50");
        assertEquals("0.00",ProductGeometry.normalize("梯形坩埚",d).get("angle"));
    }
    @Test void derivesOuterDiameterEvenWhenClientSuppliesStaleValue(){
        var stale=new HashMap<>(FLAT);stale.put("outerDiameter","40");
        assertEquals("3.00",ProductGeometry.normalize("平底坩埚",stale).get("outerDiameter"));
        assertEquals(volume("平底坩埚",FLAT),volume("平底坩埚",stale));
    }
    @Test void invalidAndRoundedBoundaryInputsReject(){
        var taper=new HashMap<>(TAPER);taper.put("lowerInnerDiameter","5");assertThrows(RuntimeException.class,()->volume("梯形坩埚",taper));
        var flat=new HashMap<>(FLAT);flat.put("wallThickness","0.004");assertThrows(RuntimeException.class,()->volume("平底坩埚",flat));
        flat.put("wallThickness","-0.004");assertThrows(RuntimeException.class,()->volume("平底坩埚",flat));
        assertThrows(RuntimeException.class,()->volume("后热器/模具",Map.of("volume","0")));
    }
    @Test void exactFieldsAndOverflowAreValidated(){
        assertThrows(RuntimeException.class,()->volume("平底坩埚",Map.of("innerDiameter","2")));
        var d=new HashMap<>(FLAT);d.put("surprise","1");assertThrows(RuntimeException.class,()->volume("平底坩埚",d));
        assertThrows(RuntimeException.class,()->volume("方形靶材/方形盖",Map.of("length","99999999999999","width","2","thickness","2")));
    }
    @Test void weightUsesRoundedVolumeAndMissingParametersStayMissing(){
        assertEquals(new BigDecimal("37.68"),ProductGeometry.weight(volume("平底坩埚",FLAT),"2"));
        assertNull(ProductGeometry.volume("平底坩埚",ProductGeometry.normalize("平底坩埚",FLAT),null,null));
        assertNull(ProductGeometry.weight(BigDecimal.ONE,null));
    }
}
