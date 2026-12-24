package com.ruoyi.metal.service;

import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.common.utils.SecurityUtils;
import com.ruoyi.metal.security.FactoryScope;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WarehouseCustomerReport {
    private final NamedParameterJdbcTemplate jdbc;
    private final FactoryScope scope;

    public WarehouseCustomerReport(JdbcTemplate jdbc, FactoryScope scope) {
        this.jdbc = new NamedParameterJdbcTemplate(jdbc);
        this.scope = scope;
    }

    public java.util.List<java.util.Map<String,Object>> materials(Long factoryId) {
        return jdbc.queryForList("SELECT CAST(material_id AS CHAR) id,material_code code,material_name name FROM metal_material WHERE factory_id=:factory AND del_flag='0' ORDER BY material_code,material_id",java.util.Map.of("factory",scope.resolveFactory(factoryId)));
    }

    private static final String STOCK = """
        WITH stock AS (
          SELECT s.id,s.material_id,s.product_id,s.category,s.measurement_mode,w.name warehouseName,
                 s.identity_snapshot->>'$.code' code,
                 COALESCE(NULLIF(s.identity_snapshot->>'$.metalTypeId','null'),'0') metalTypeId,
                 COALESCE(NULLIF(s.identity_snapshot->>'$.metalType',''),NULLIF(s.identity_snapshot->>'$.metalTypeName',''),'未分类') metalType,
                 COALESCE(NULLIF(s.identity_snapshot->>'$.name',''),s.identity_snapshot->>'$.materialType') name
          FROM metal_storage_stock s JOIN metal_warehouse w ON w.factory_id=s.factory_id AND w.warehouse_id=s.warehouse_id
          WHERE s.factory_id=:factory AND s.warehouse_id=:warehouse
        )
        """;
    private static final String OWNER = "CASE WHEN r.owner=0 THEN '工厂自有' ELSE COALESCE(c.customer_name,CAST(r.owner AS CHAR)) END customer";
    private static final String FROM = """
         FROM records r JOIN stock s ON s.id=r.stock_id
         LEFT JOIN metal_customer c ON c.customer_id=r.owner AND c.factory_id=:factory
        """;
    private static final String HOLDINGS = """
        SELECT o.stock_id,o.owner_id owner,o.weight held,o.quantity pieces,0 owed,0 owedPieces,0 due,0 duePieces
        FROM metal_storage_ownership o JOIN stock s ON s.id=o.stock_id
        WHERE o.factory_id=:factory AND (o.weight<>0 OR o.quantity<>0)
        """;
    private static final String DEBTS = """
         UNION ALL SELECT d.stock_id,GREATEST(d.creditor_id,d.debtor_id),0,0,
           IF(d.debtor_id=0,d.remaining_weight,0),IF(d.debtor_id=0,d.remaining_quantity,0),
           IF(d.creditor_id=0,d.remaining_weight,0),IF(d.creditor_id=0,d.remaining_quantity,0)
         FROM metal_storage_debt d JOIN stock s ON s.id=d.stock_id
         WHERE d.factory_id=:factory AND (d.remaining_weight<>0 OR d.remaining_quantity<>0)
        """;

    // Customer quantities come from ownership changes. Physical entries are shared between owners.
    private static final String MOVEMENTS = """
        SELECT l.stock_id,l.owner_id owner,l.event_id,l.id seq,
          CASE WHEN EXISTS(SELECT 1 FROM metal_storage_entry p WHERE p.event_id=l.event_id AND p.stock_id=l.stock_id AND p.ledger='PHYSICAL')
               THEN IF(l.weight_delta>0 OR (l.weight_delta=0 AND l.quantity_delta>0),'实物入库','实物出库')
               ELSE '料权变动' END movement,l.weight_delta weight,l.quantity_delta pieces
        FROM metal_storage_entry l JOIN stock s ON s.id=l.stock_id
        WHERE l.factory_id=:factory AND l.ledger='OWNERSHIP' AND (l.weight_delta<>0 OR l.quantity_delta<>0)
        """;
    private static final String DEBT_MOVEMENTS = """
         UNION ALL SELECT d.stock_id,GREATEST(d.debtor_id,d.creditor_id),d.event_id,d.id,
           IF(d.debtor_id=0,'工厂欠客户','客户欠工厂'),d.original_weight,d.original_quantity
         FROM metal_storage_debt d JOIN stock s ON s.id=d.stock_id WHERE d.factory_id=:factory
         UNION ALL SELECT d.stock_id,GREATEST(d.debtor_id,d.creditor_id),t.event_id,t.id,
           IF(d.debtor_id=0,'工厂欠客户','客户欠工厂'),-t.weight,-t.quantity
         FROM metal_storage_debt_settlement t JOIN metal_storage_debt d ON d.id=t.debt_id AND d.factory_id=t.factory_id
         JOIN stock s ON s.id=d.stock_id WHERE t.factory_id=:factory
         UNION ALL SELECT d.stock_id,GREATEST(d.debtor_id,d.creditor_id),rev.id,d.id,
           IF(d.debtor_id=0,'工厂欠客户','客户欠工厂'),-d.original_weight,-d.original_quantity
         FROM metal_storage_debt d JOIN stock s ON s.id=d.stock_id
         JOIN metal_storage_event orig ON orig.id=d.event_id AND orig.factory_id=d.factory_id
         JOIN metal_storage_event rev ON rev.document_id=orig.reversed_by AND rev.factory_id=d.factory_id AND rev.action='REVERSAL'
         WHERE d.factory_id=:factory
        """;

    public record Result(List<Map<String,Object>> rows,long total,String ledgerVersion) {}

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Result rows(Long factoryId,long warehouseId,Long customerId,String view,
                                         String materialId,boolean byMetal,String metalTypeId,Long groupStockId,LocalDate start,LocalDate end,Integer page,String expectedVersion) {
        var params=new MapSqlParameterSource("factory",scope.resolveFactory(factoryId)).addValue("warehouse",warehouseId);
        String ledgerVersion=jdbc.queryForObject(
            "SELECT CAST(COALESCE(MAX(id),0) AS CHAR) FROM metal_storage_event WHERE factory_id=:factory",params,String.class);
        if(expectedVersion!=null && !expectedVersion.equals(ledgerVersion))
            throw new ServiceException("工厂仓储账本已有新过账，请刷新后重新核对",409);
        boolean debt=scope.isAdmin() || SecurityUtils.hasPermi("metal:material-debt:list");
        String where=" WHERE 1=1";
        String count=page==null?"":"COUNT(*) OVER() totalRows,";
        if(customerId!=null){params.addValue("owner",customerId);where+=" AND r.owner=:owner";}
        if(metalTypeId!=null){params.addValue("metal",metalTypeId);where+=" AND s.metalTypeId=:metal";}
        if(groupStockId!=null){
            params.addValue("groupStock",groupStockId);
            where+="""
                 AND EXISTS(SELECT 1 FROM stock g WHERE g.id=:groupStock AND g.metalTypeId=s.metalTypeId
                   AND g.category=s.category AND g.material_id<=>s.material_id AND g.product_id<=>s.product_id
                   AND g.code<=>s.code AND g.name<=>s.name AND g.measurement_mode=s.measurement_mode)
                """;
        }
        if(materialId!=null && !materialId.isBlank()){
            if(!materialId.matches("[1-9][0-9]{0,18}"))throw new com.ruoyi.common.exception.ServiceException("请选择有效物料");
            params.addValue("materialId",new java.math.BigDecimal(materialId));
            where+=" AND s.material_id=:materialId";
        }
        if("summary".equals(view)){
            String dimensions=byMetal ? "" : ",s.category,s.material_id,s.product_id,s.code,s.name,s.measurement_mode";
            String columns=byMetal ? "" : ",CAST(MIN(s.id) AS CHAR) groupStockId,s.category,s.code,s.name,s.measurement_mode mode";
            String debtColumns=debt ? """
                ,SUM(owed) owed,SUM(due) due,
                SUM(IF(s.measurement_mode='PIECE',owedPieces,NULL)) owedPieces,
                SUM(IF(s.measurement_mode='PIECE',duePieces,NULL)) duePieces
                """ : "";
            String sql=STOCK+", records AS ("+HOLDINGS+(debt?DEBTS:"")+") SELECT "+count+"CAST(r.owner AS CHAR) customerId,"+OWNER+columns+"""
                ,s.warehouseName,s.metalTypeId,MAX(s.metalType) metalType,SUM(held) held,
                SUM(IF(s.measurement_mode='PIECE',pieces,NULL)) pieces
                """+debtColumns+FROM+where+" GROUP BY r.owner,customer,s.warehouseName,s.metalTypeId"+dimensions
                +" ORDER BY customer,r.owner,metalType,s.metalTypeId"+dimensions;
            return fetch(sql,params,page,ledgerVersion);
        }
        if(!"detail".equals(view))throw new ServiceException("请选择客户存欠汇总或进出明细",400);
        if(start!=null && end!=null && end.isBefore(start))throw new ServiceException("结束日期须晚于或等于开始日期",400);
        if(start!=null){params.addValue("start",start);where+=" AND doc.business_date>=:start";}
        if(end!=null){params.addValue("end",end);where+=" AND doc.business_date<=:end";}
        String sql=STOCK+", records AS ("+MOVEMENTS+(debt?DEBT_MOVEMENTS:"")+") SELECT "+count+OWNER+"""
            ,s.warehouseName,s.metalTypeId,s.metalType,s.code,s.name,s.category,r.movement,r.weight,IF(s.measurement_mode='PIECE',r.pieces,NULL) pieces,
            DATE_FORMAT(doc.business_date,'%Y-%m-%d') businessDate,doc.number,doc.type,CAST(doc.id AS CHAR) documentId,
            COALESCE(original.number,compensation.number) relatedNumber
            """+FROM+"""
            JOIN metal_storage_event e ON e.id=r.event_id AND e.factory_id=:factory
            JOIN metal_storage_document doc ON doc.id=e.document_id AND doc.factory_id=e.factory_id
            LEFT JOIN metal_storage_document original ON doc.type='REVERSAL' AND original.id=CAST(doc.data->>'$.reverseDocumentId' AS UNSIGNED) AND original.factory_id=e.factory_id
            LEFT JOIN metal_storage_document compensation ON compensation.id=e.reversed_by AND compensation.factory_id=e.factory_id
            """+where+" ORDER BY doc.business_date DESC,doc.id DESC,e.id,r.seq,r.movement";
        return fetch(sql,params,page,ledgerVersion);
    }

    private Result fetch(String sql,MapSqlParameterSource params,Integer page,String ledgerVersion){
        String pageSql=sql;
        if(page!=null){
            if(page<1)throw new ServiceException("页码无效",400);
            pageSql+=" LIMIT 16 OFFSET :offset";
            params.addValue("offset",(page-1L)*16);
        }
        var rows=jdbc.queryForList(pageSql,params);
        long total=rows.size();
        if(page!=null && page>1 && rows.isEmpty()){
            // An empty offset page carries no window count. Read a counted row in the same snapshot.
            var first=jdbc.queryForList(sql+" LIMIT 1",params);
            if(!first.isEmpty())total=((Number)first.get(0).get("totalRows")).longValue();
        }
        for(var row:rows){
            if(page!=null)total=((Number)row.remove("totalRows")).longValue();
            row.replaceAll((key,value)->value instanceof java.math.BigDecimal decimal?decimal.toPlainString():value);
        }
        return new Result(rows,total,ledgerVersion);
    }
}
