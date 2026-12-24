package com.ruoyi.metal.service;

import com.alibaba.fastjson2.JSON;
import com.ruoyi.common.core.domain.entity.SysUser;
import com.ruoyi.common.core.domain.model.LoginUser;
import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.metal.security.FactoryScope;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.Connection;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** New disposable schema only; no application database or existing audit schema is accepted. */
@EnabledIfEnvironmentVariable(named="PRODUCTION_BATCH_P4_TEST_JDBC_URL",matches=ProductionBatchP4MysqlTest.ISOLATED_URL)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ProductionBatchP4MysqlTest {
    static final String ISOLATED_URL="jdbc:mysql://127\\.0\\.0\\.1:(?:3323|3334)/production_batch_p4_20261112_[a-f0-9]{10}(?:\\?.*)?";
    static final long F=9001, WAREHOUSE=9101, CUSTOMER=9201, MATERIAL=9401, PRODUCT=9501, ORDER=9701, ITEM=9801;
    static final Path MIGRATIONS=Path.of("../ruoyi-admin/src/main/resources/db/migration");
    static JdbcTemplate jdbc;
    static TransactionTemplate tx;
    static final Map<String,List<Map<String,Object>>> history=new LinkedHashMap<>();
    static final Map<String,String> historyColumns=new LinkedHashMap<>();
    static final List<String> HISTORY_TABLES=List.of("metal_production_order","metal_production_order_item","metal_production_order_step","metal_production_execution","metal_production_execution_event","metal_storage_document","metal_storage_document_line","metal_storage_event","metal_storage_stock","metal_storage_ownership","metal_storage_entry");

    @BeforeAll static void initializeOnlyEmptyIsolatedSchema()throws Exception {
        String url=System.getenv("PRODUCTION_BATCH_P4_TEST_JDBC_URL");
        assertTrue(url.matches(ISOLATED_URL));
        var ds=new DriverManagerDataSource(url,System.getenv("PRODUCTION_BATCH_P4_TEST_USER"),System.getenv("PRODUCTION_BATCH_P4_TEST_PASSWORD"));
        jdbc=new JdbcTemplate(ds);tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
        int port=java.net.URI.create(url.substring(5)).getPort();
        assertEquals(port,jdbc.queryForObject("SELECT @@port",Integer.class));
        if(port==3334){
            Path dedicated=Path.of("../../.runtime/customer-feedback-20261126/batch-mysql-3334/data").toRealPath();
            assertEquals(dedicated,Path.of(jdbc.queryForObject("SELECT @@datadir",String.class)).toRealPath(),"Dedicated test instance required");
        }
        assertTrue(jdbc.queryForObject("SELECT DATABASE()",String.class).matches("production_batch_p4_20261112_[a-f0-9]{10}"));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()",Integer.class),"Refuse to modify a used schema");
        try(Connection connection=ds.getConnection()) {
            var same=new JdbcTemplate(new SingleConnectionDataSource(connection,true));
            List<Path> scripts;
            try(var paths=Files.list(MIGRATIONS)){scripts=paths.filter(p->p.getFileName().toString().matches("V[0-9]+__.*\\.sql")).filter(p->version(p)<82).sorted(Comparator.comparingInt(ProductionBatchP4MysqlTest::version)).toList();}
            boolean migrated73=false,migrated80=false;
            for(Path script:scripts){
                if(version(script)>73&&!migrated73){ProcessTypeMigration.migrate(same);migrated73=true;}
                if(version(script)>80&&!migrated80){ProcessRuleMigration.migrate(same);assertEquals(0,same.queryForObject("SELECT COUNT(*) FROM metal_material WHERE NULLIF(TRIM(material_name),'') IS NULL AND NULLIF(TRIM(material_type),'') IS NULL",Integer.class));same.update("UPDATE metal_material SET material_name=TRIM(material_type) WHERE NULLIF(TRIM(material_name),'') IS NULL");migrated80=true;}
                execute(connection,script);
            }
        }
        seedHistoricalStock();
        for(String table:HISTORY_TABLES){
            String columns=String.join(",",jdbc.queryForList("SELECT COLUMN_NAME FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name=? ORDER BY ORDINAL_POSITION",String.class,table).stream().map(s->"`"+s+"`").toList());
            historyColumns.put(table,columns);history.put(table,jdbc.queryForList("SELECT "+columns+" FROM "+table+" ORDER BY 1"));
        }
        try(Connection connection=ds.getConnection();var paths=Files.list(MIGRATIONS)){
            var remaining=paths.filter(p->p.getFileName().toString().matches("V[0-9]+__.*\\.sql"))
                    .filter(p->version(p)>=82).sorted(Comparator.comparingInt(ProductionBatchP4MysqlTest::version)).toList();
            for(Path migration:remaining)execute(connection,migration);
        }
    }
    static int version(Path path){return Integer.parseInt(path.getFileName().toString().split("__")[0].substring(1));}
    static void execute(Connection connection,Path path)throws Exception {
        String sql=Files.readString(path,StandardCharsets.UTF_8);if(sql.startsWith("\uFEFF"))sql=sql.substring(1);
        ScriptUtils.executeSqlScript(connection,new EncodedResource(new ByteArrayResource(sql.getBytes(StandardCharsets.UTF_8),path.getFileName().toString()),StandardCharsets.UTF_8));
    }
    static void seedHistoricalStock(){
        jdbc.update("INSERT INTO metal_factory(factory_id,factory_name,area,address) VALUES(7001,'P2 historical',1,'synthetic')");
        jdbc.update("INSERT INTO metal_production_line(production_line_id,production_line_code,production_line_name,factory_id) VALUES(7101,'P2-H-L','history line',7001)");
        jdbc.update("INSERT INTO metal_product(product_id,factory_id,product_code,product_name,product_category,product_type,metal_type_id,dimensions,unit) VALUES(7201,7001,'P2-H-P','history product','铱杆实心','杆实心',1,'{}','件')");
        jdbc.update("INSERT INTO metal_process_type(type_id,factory_id,type_name) VALUES(7301,7001,'P2 history type')");
        jdbc.update("INSERT INTO metal_process(process_id,factory_id,process_name,process_type,semantic_code) VALUES(7401,7001,'history process',7301,'NORMAL')");
        jdbc.update("INSERT INTO metal_production_order(id,order_no,factory_id,production_line_id,owner_id,processing_type,order_date,factory_name,line_name,owner_name,request_id,request_actor,request_hash,create_by,creator_name,flow_version) VALUES(7501,'P2-HISTORY',7001,7101,1,'DIRECT_CUSTOM',CURRENT_DATE,'history','history','test',?,1,REPEAT('a',64),'test','test',1)",UUID.randomUUID().toString());
        jdbc.update("INSERT INTO metal_production_order_item(id,order_id,sequence_no,product_id,quantity,product_snapshot) VALUES(7601,7501,1,7201,30,JSON_OBJECT('name','history'))");
        jdbc.update("INSERT INTO metal_production_order_step(id,item_id,sequence_no,process_id,process_name,process_snapshot,semantic_code,output_category,output_form,measurement_mode) VALUES(76011,7601,1,7401,'history','{}','NORMAL','SEMI','SEMI','PIECE')");
        jdbc.update("INSERT INTO metal_production_execution(id,factory_id,order_id,order_item_id,order_step_id,processor_id,planned_quantity,inherited_snapshot,create_by,input_weight,output_weight,input_quantity,output_quantity) VALUES(7701,7001,7501,7601,76011,1,30,'[]',1,300,300,30,30)");
        jdbc.update("INSERT INTO metal_storage_document(id,factory_id,number,kind,type,status,order_id,execution_id,creator_id,reviewer_id,business_date,data) VALUES(7801,7001,'P2-HIST-DOC','IN','SEMI_IN','POSTED',7501,7701,1,1,CURRENT_DATE,JSON_OBJECT('history','keep'))");
        jdbc.update("INSERT INTO metal_storage_document_line(id,factory_id,document_id,sequence_no,data) VALUES(7802,7001,7801,1,JSON_OBJECT('netWeight','300.00','quantity',30))");
        jdbc.update("INSERT INTO metal_storage_event(id,factory_id,document_id,line_id,action,request_hash,result) VALUES(7902,7001,7801,7802,'INBOUND',REPEAT('c',64),'{}')");
        jdbc.update("INSERT INTO metal_warehouse(warehouse_id,factory_id,name,create_by) VALUES(7901,7001,'history warehouse','test')");
        jdbc.update("INSERT INTO metal_storage_stock(id,factory_id,warehouse_id,category,product_id,identity_key,identity_snapshot,measurement_mode,batch_no,origin_order_id,origin_step_id,origin_document_id,origin_line_id,net_weight,quantity) VALUES(7903,7001,7901,'SEMI',7201,REPEAT('d',64),JSON_OBJECT('frozen','history','originCustomerWeight','100.00','originFactoryWeight','200.00'),'PIECE','ST-P2-H',7501,76011,7801,7802,300,30)");
        jdbc.update("INSERT INTO metal_storage_ownership VALUES(7001,7903,0,300,30)");
        jdbc.update("INSERT INTO metal_storage_entry(event_id,factory_id,stock_id,owner_id,ledger,weight_delta,quantity_delta,reason) VALUES(7902,7001,7903,0,'PHYSICAL',300,30,'RECEIPT')");
        jdbc.update("INSERT INTO metal_production_execution_event(factory_id,execution_id,document_id,line_id,event_type,stock_id,weight,quantity,customer_weight,factory_weight) VALUES(7001,7701,7801,7802,'OUTPUT',7903,300,30,100,200)");
    }

    @Test @Order(1) void migrationPartitionsHistoricalStockWithoutRewritingAnyOriginalColumn(){
        history.forEach((table,rows)->assertEquals(rows,jdbc.queryForList("SELECT "+historyColumns.get(table)+" FROM "+table+" ORDER BY 1"),table));
        var slice=jdbc.queryForMap("SELECT * FROM metal_storage_batch_slice WHERE stock_id=7903");
        assertNull(slice.get("batch_id"));assertEquals("UNASSIGNED",slice.get("slice_kind"));
        assertEquals(new BigDecimal("300.00"),slice.get("weight"));assertEquals(30L,((Number)slice.get("quantity")).longValue());
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM metal_storage_batch_slice_entry",Integer.class));
        assertAllBalanced();
    }

    @Test @Order(2) void schemaRejectsDuplicateUnassignedAndWrongStockOwnerReferences(){
        tx.executeWithoutResult(status->{
            assertThrows(DataAccessException.class,()->jdbc.update("INSERT INTO metal_storage_batch_slice(factory_id,stock_id,batch_id,slice_kind,weight,quantity) VALUES(7001,7903,NULL,'UNASSIGNED',0,0)"));
            assertThrows(DataAccessException.class,()->jdbc.update("INSERT INTO metal_storage_batch_slice(factory_id,stock_id,batch_id,slice_kind,weight,quantity) VALUES(7001,7903,NULL,'BATCH',0,0)"));
            assertThrows(DataAccessException.class,()->jdbc.update("UPDATE metal_storage_batch_slice SET weight=-1 WHERE stock_id=7903"));
            long historySlice=jdbc.queryForObject("SELECT id FROM metal_storage_batch_slice WHERE stock_id=7903",Long.class);
            assertThrows(DataAccessException.class,()->jdbc.update("INSERT INTO metal_storage_batch_slice_owner(factory_id,stock_slice_id,owner_id,weight,quantity) VALUES(9999,?,99,0,0)",historySlice));
            status.setRollbackOnly();
        });
    }

    static void seedCurrentBusiness(){
        jdbc.update("INSERT INTO metal_factory(factory_id,factory_name,area,address) VALUES(9001,'P2 current',1,'synthetic')");
        jdbc.update("UPDATE sys_user SET factory_id=9001 WHERE user_id=1");
        jdbc.update("UPDATE sys_role SET factory_id=? WHERE role_id=1",F);
        jdbc.update("INSERT IGNORE INTO sys_role_menu(role_id,menu_id) SELECT 1,menu_id FROM sys_menu WHERE perms IN ('metal:warehouse-order:receive','metal:warehouse-order:accept') AND status='0'");
        jdbc.update("INSERT INTO metal_warehouse(warehouse_id,factory_id,name,create_by) VALUES(9101,9001,'P2 warehouse','test')");
        jdbc.update("INSERT INTO metal_production_line(production_line_id,production_line_code,production_line_name,factory_id) VALUES(9151,'P2-C-L','P2 current line',9001)");
        jdbc.update("INSERT INTO metal_customer(customer_id,factory_id,customer_name,company_name,address,contact_name,contact_phone) VALUES(9201,9001,'P2 customer','P2 company','isolated','tester','13800138000')");
        jdbc.update("INSERT INTO metal_type(metal_type_id,factory_id,name) VALUES(9301,9001,'P2 iridium')");
        jdbc.update("INSERT INTO metal_material(material_id,factory_id,material_code,material_name,material_type,specification,metal_type_id,measurement_mode,material_form) VALUES(9401,9001,'P2-RAW','P2 raw','铱块','P2',9301,'PIECE','METAL')");
        jdbc.update("INSERT INTO metal_product(product_id,factory_id,product_code,product_name,product_category,product_type,metal_type_id,specification,purity,dimensions,unit) VALUES(9501,9001,'P2-P','P2 product','铱杆实心','杆实心',9301,'P2',99,'{}','件')");
        jdbc.update("INSERT INTO metal_process_type(type_id,factory_id,type_name) VALUES(9601,9001,'P2 ordinary')");
        for(int seq=1;seq<=3;seq++)jdbc.update("INSERT INTO metal_process(process_id,factory_id,process_name,process_type,semantic_code) VALUES(?,9001,?,9601,'NORMAL')",9601+seq,"P2 stage "+seq);
        jdbc.update("INSERT INTO metal_production_order(id,order_no,factory_id,customer_id,production_line_id,owner_id,processing_type,order_date,factory_name,line_name,owner_name,request_id,request_actor,request_hash,create_by,creator_name,flow_version) VALUES(9701,'P2-ORDER',9001,9201,9151,1,'SHORTAGE_CUSTOM',CURRENT_DATE,'P2 current','P2 line','tester',?,1,REPEAT('e',64),'test','test',1)",UUID.randomUUID().toString());
        jdbc.update("INSERT INTO metal_production_order_item(id,order_id,sequence_no,product_id,quantity,product_snapshot) VALUES(9801,9701,1,9501,100,JSON_OBJECT('name','P2 product','metalTypeId','9301','specification','P2','purity','99','code','P2-P'))");
        for(int seq=1;seq<=3;seq++)jdbc.update("INSERT INTO metal_production_order_step(id,item_id,sequence_no,process_id,process_name,process_snapshot,semantic_code,output_category,output_form,measurement_mode) VALUES(?,9801,?,?,?,JSON_OBJECT('node',?),'NORMAL',?,'SEMI','PIECE')",98010+seq,seq,9601+seq,"P2 stage "+seq,seq,seq==3?"PRODUCT":"SEMI");
    }
    static void login(){var user=new SysUser();user.setUserId(1L);user.setUserName("p2-test");user.setFactoryId(F);var login=new LoginUser(1L,1L,user,Set.of("*:*:*"));SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(login,null,login.getAuthorities()));}
    @AfterEach void logout(){SecurityContextHolder.clearContext();}
    FactoryScope scope(){
        var scope=mock(FactoryScope.class);when(scope.isAdmin()).thenReturn(true);when(scope.resolveFactory(any())).thenAnswer(i->{Long f=i.getArgument(0);return f==null?F:f;});
        doAnswer(i->{Collection<Long> ids=i.getArgument(0);for(long id:ids)jdbc.queryForList("SELECT factory_id FROM metal_factory WHERE factory_id=? FOR UPDATE",id);return null;}).when(scope).lockFactories(any());return scope;
    }
    ProductionExecutionService executions(){return new ProductionExecutionService(jdbc,scope());}
    ProductionBatchService batches(){var scope=scope();return new ProductionBatchService(jdbc,scope,new ProductionExecutionService(jdbc,scope));}
    StorageReservationService reservations(){return new StorageReservationService(jdbc,scope());}
    StorageOrderService orders(){var scope=scope();return new StorageOrderService(jdbc,scope,new StorageLedgerService(jdbc,scope),new ProductionExecutionService(jdbc,scope),new StorageReservationService(jdbc,scope));}
    static Map<String,Object> command(){var m=new LinkedHashMap<String,Object>();m.put("factoryId",String.valueOf(F));m.put("requestId",UUID.randomUUID().toString());return m;}
    static long id(Object id){return Long.parseLong(id.toString());}
    static Map<String,Object> line(String weight,int quantity){var l=new LinkedHashMap<String,Object>();l.put("warehouseId",String.valueOf(WAREHOUSE));l.put("netWeight",weight);l.put("quantity",quantity);return l;}
    Map<String,Object> post(Map<String,Object> body){
        return approve(submit(body));
    }
    Map<String,Object> submit(Map<String,Object> body){
        var service=orders();var created=service.create(body);long id=id(created.get("id"));
        var submit=command();submit.put("version",created.get("version"));submit.put("reviewRound",created.get("reviewRound"));
        return service.action(id,"submit",submit);
    }
    Map<String,Object> approve(Map<String,Object> submitted){
        var review=command();review.put("version",submitted.get("version"));review.put("reviewRound",submitted.get("reviewRound"));
        var actuals=new ArrayList<Map<String,Object>>();
        for(var raw:StorageSupport.maps(submitted.get("lines"))){var actual=new LinkedHashMap<String,Object>();actual.put("id",raw.get("id"));actual.put("actualNetWeight",raw.get("netWeight"));actual.put("actualQuantity",raw.get("quantity"));actuals.add(actual);}
        review.put("lines",actuals);var posted=orders().action(id(submitted.get("id")),"review",review);assertEquals("POSTED",posted.get("status"));return posted;
    }
    Map<String,Object> document(String type,List<Map<String,Object>> lines){var d=command();d.put("type",type);d.put("date","2026-11-12");d.put("reviewerId","1");d.put("lines",lines);return d;}
    long rawStock(){var l=line("1000.00",100);l.put("materialId",String.valueOf(MATERIAL));l.put("ownerId","0");l.put("form","METAL");l.put("purity","99");return id(StorageSupport.maps(post(document("RAW_IN",List.of(l))).get("lines")).get(0).get("stockId"));}
    Map<String,Object> dispatchReservation(long stock,long slice,String weight,int qty){
        var l=line(weight,qty);l.put("stockId",String.valueOf(stock));l.put("stockSliceId",String.valueOf(slice));l.put("sliceVersion",jdbc.queryForObject("SELECT version FROM metal_storage_batch_slice WHERE id=?",Integer.class,slice));l.put("stockVersion",jdbc.queryForObject("SELECT version FROM metal_storage_stock WHERE id=?",Integer.class,stock));l.put("reservationLineId",UUID.randomUUID().toString());
        var body=command();body.put("sessionId",UUID.randomUUID().toString());body.put("reservationVersion",0);body.put("type","RAW_OUT");body.put("customerId",String.valueOf(CUSTOMER));body.put("lines",List.of(l));return body;
    }
    static long slice(long stock,long batch){return jdbc.queryForObject("SELECT id FROM metal_storage_batch_slice WHERE factory_id=? AND stock_id=? AND batch_key=?",Long.class,F,stock,batch);}
    Map<String,Object> createBatch(int planned){var body=command();body.put("orderId",String.valueOf(ORDER));body.put("orderItemId",String.valueOf(ITEM));body.put("orderVersion",jdbc.queryForObject("SELECT version FROM metal_production_order WHERE id=?",Integer.class,ORDER));body.put("plannedQuantity",planned);return batches().create(body);}
    long start(long batch,int step){var body=command();body.put("batchVersion",jdbc.queryForObject("SELECT version FROM metal_production_batch WHERE id=?",Integer.class,batch));body.put("intent","START_STAGE");body.put("orderStepId",String.valueOf(98010+step));body.put("processorId","1");return id(batches().start(batch,body).get("executionId"));}
    Map<String,Object> issue(long batch,long execution,long stock,long sourceSlice,String weight,int qty,long owner){
        var l=line(weight,qty);l.put("stockId",String.valueOf(stock));l.put("stockSliceId",String.valueOf(sourceSlice));l.put("sliceVersion",jdbc.queryForObject("SELECT version FROM metal_storage_batch_slice WHERE id=?",Integer.class,sourceSlice));l.put("stockVersion",jdbc.queryForObject("SELECT version FROM metal_storage_stock WHERE id=?",Integer.class,stock));
        l.put("reservationLineId",UUID.randomUUID().toString());l.put("allocations",List.of(Map.of("ownerId",String.valueOf(owner),"weight",weight,"quantity",qty)));
        var reserve=command();reserve.put("sessionId",UUID.randomUUID().toString());reserve.put("reservationVersion",0);reserve.put("type","PRODUCTION_OUT");reserve.put("orderId",String.valueOf(ORDER));reserve.put("batchId",String.valueOf(batch));reserve.put("executionId",String.valueOf(execution));reserve.put("lines",List.of(l));
        var reserved=reservations().replace(reserve);var body=document("PRODUCTION_OUT",StorageSupport.maps(reserved.get("lines")));body.put("orderId",String.valueOf(ORDER));body.put("batchId",String.valueOf(batch));body.put("executionId",String.valueOf(execution));body.put("sessionId",reserved.get("sessionId"));body.put("reservationVersion",reserved.get("version"));return post(body);
    }
    void close(long execution){var body=command();body.put("version",jdbc.queryForObject("SELECT version FROM metal_production_execution WHERE id=?",Integer.class,execution));body.put("physicalChecked",true);body.put("reason","P2 isolated stage completion");executions().close(execution,body);}

    @Test @Order(3) void realReservationReviewAndThreeStagesKeepOneBatchAndDoNotRepeatDebt(){
        seedCurrentBusiness();login();
        tx.executeWithoutResult(status->{
            long stock=rawStock();assertAllBalanced();long batch=id(createBatch(100).get("batchId"));
            long firstExecution=0;String originalNumber=jdbc.queryForObject("SELECT number FROM metal_production_batch WHERE id=?",String.class,batch);
            for(int step=1;step<=3;step++){
                long execution=start(batch,step);if(step==1)firstExecution=execution;
                issue(batch,execution,stock,slice(stock,step==1?0:batch),"1000.00",100,step==1?0:CUSTOMER);
                assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM metal_storage_debt WHERE work_order_id=?",Integer.class,ORDER));
                var output=line("1000.00",100);output.put("productId",String.valueOf(PRODUCT));output.put("purity","99");var body=document(step==3?"PRODUCT_IN":"SEMI_IN",List.of(output));body.put("orderId",String.valueOf(ORDER));body.put("batchId",String.valueOf(batch));body.put("executionId",String.valueOf(execution));
                var posted=post(body);stock=id(StorageSupport.maps(posted.get("lines")).get(0).get("stockId"));assertEquals(batch,jdbc.queryForObject("SELECT batch_id FROM metal_storage_document WHERE id=?",Long.class,id(posted.get("id"))));
                assertEquals(batch,jdbc.queryForObject("SELECT batch_id FROM metal_storage_batch_slice WHERE stock_id=?",Long.class,stock));
                close(execution);assertAllBalanced();
            }
            assertEquals(3,jdbc.queryForObject("SELECT COUNT(*) FROM metal_production_execution WHERE batch_id=?",Integer.class,batch));assertEquals(originalNumber,jdbc.queryForObject("SELECT number FROM metal_production_batch WHERE id=?",String.class,batch));
            assertEquals(new BigDecimal("1000.00"),jdbc.queryForObject("SELECT SUM(remaining_weight) FROM metal_storage_debt WHERE work_order_id=?",BigDecimal.class,ORDER));
            assertEquals(6,jdbc.queryForObject("SELECT COUNT(*) FROM metal_production_execution_event WHERE execution_id IN (SELECT id FROM metal_production_execution WHERE batch_id=?)",Integer.class,batch));
            assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM metal_storage_reservation_session WHERE factory_id=? AND status='BOUND'",Integer.class,F));
            var finish=command();finish.put("version",jdbc.queryForObject("SELECT version FROM metal_production_batch WHERE id=?",Integer.class,batch));finish.put("reason","All three stages and final receipt verified");
            var finished=batches().complete(batch,finish);assertEquals("COMPLETED",finished.get("lifecycle"));assertEquals(finished,batches().complete(batch,finish));
            var orderFinish=command();orderFinish.put("version",jdbc.queryForObject("SELECT version FROM metal_production_order WHERE id=?",Integer.class,ORDER));
            assertEquals("COMPLETED",executions().complete(ORDER,orderFinish).get("status"));
            assertEquals(new BigDecimal("1000.00"),jdbc.queryForObject("SELECT SUM(remaining_weight) FROM metal_storage_debt WHERE work_order_id=?",BigDecimal.class,ORDER),"Production completion must not settle material debt");
            assertAllBalanced();
            assertThrows(ServiceException.class,()->start(batch,1));assertTrue(firstExecution>0);status.setRollbackOnly();
        });
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM metal_production_batch WHERE factory_id=?",Integer.class,F));
    }

    @Test @Order(4) void multipleSlicesCannotSpendAnotherSlicesPhysicalQuantityOrOwnership(){
        login();tx.executeWithoutResult(status->{
            long stock=rawStock(),unassigned=slice(stock,0);long a=id(createBatch(30).get("batchId")),b=id(createBatch(70).get("batchId"));
            // Synthetic partitions exercise P2 guards; this is not a P3 split operation.
            jdbc.update("UPDATE metal_storage_batch_slice SET weight=0,quantity=0 WHERE id=?",unassigned);
            jdbc.update("UPDATE metal_storage_batch_slice_owner SET weight=0,quantity=0 WHERE stock_slice_id=?",unassigned);
            jdbc.update("UPDATE metal_storage_ownership SET weight=700,quantity=70 WHERE stock_id=? AND owner_id=0",stock);
            jdbc.update("INSERT INTO metal_storage_ownership VALUES(?,?,?,300,30)",F,stock,CUSTOMER);
            jdbc.update("INSERT INTO metal_storage_batch_slice(factory_id,stock_id,batch_id,slice_kind,weight,quantity) VALUES(?,?,?,'BATCH',300,30),(?,?,?,'BATCH',700,70)",F,stock,a,F,stock,b);
            long as=slice(stock,a),bs=slice(stock,b);
            jdbc.update("INSERT INTO metal_storage_batch_slice_owner VALUES(?,?,?,300,30),(?,?,0,700,70)",F,as,CUSTOMER,F,bs);
            assertAllBalanced();
            assertThrows(ServiceException.class,()->reservations().replace(dispatchReservation(stock,as,"400.00",40)));
            assertThrows(ServiceException.class,()->reservations().replace(dispatchReservation(stock,bs,"100.00",10)));
            var successful=reservations().replace(dispatchReservation(stock,as,"300.00",30));
            assertEquals("TEMP",successful.get("status"));
            assertEquals(as,jdbc.queryForObject("SELECT DISTINCT stock_slice_id FROM metal_storage_reservation WHERE session_id=?",Long.class,successful.get("sessionId")));
            assertThrows(ServiceException.class,()->reservations().replace(dispatchReservation(stock,as,"10.00",1)));
            assertAllBalanced();status.setRollbackOnly();
        });
    }

    @Test @Order(5) void rawReturnAndReversalKeepPartitionTotalsAndOriginalIssueReference(){
        login();tx.executeWithoutResult(status->{
            long stock=rawStock(),rawSlice=slice(stock,0),batch=id(createBatch(100).get("batchId")),execution=start(batch,1);
            var issued=issue(batch,execution,stock,rawSlice,"1000.00",100,0);long issueLine=id(StorageSupport.maps(issued.get("lines")).get(0).get("id"));
            var returned=line("100.00",10);returned.put("stockId",String.valueOf(stock));returned.put("stockSliceId",String.valueOf(rawSlice));returned.put("issueLineId",String.valueOf(issueLine));
            var returnBody=document("RAW_RETURN",List.of(returned));returnBody.put("orderId",String.valueOf(ORDER));returnBody.put("batchId",String.valueOf(batch));returnBody.put("executionId",String.valueOf(execution));
            var postedReturn=post(returnBody);assertEquals(new BigDecimal("100.00"),jdbc.queryForObject("SELECT weight FROM metal_storage_batch_slice WHERE id=?",BigDecimal.class,rawSlice));
            assertEquals(new BigDecimal("100.00"),jdbc.queryForObject("SELECT returned_weight FROM metal_storage_issue_allocation WHERE line_id=?",BigDecimal.class,issueLine));assertAllBalanced();
            var reverse=command();reverse.put("version",postedReturn.get("version"));reverse.put("reviewRound",postedReturn.get("reviewRound"));reverse.put("reviewerId","1");reverse.put("reason","isolated return reversal");
            var reverseDraft=orders().action(id(postedReturn.get("id")),"reverse",reverse);
            var review=command();review.put("version",reverseDraft.get("version"));review.put("reviewRound",reverseDraft.get("reviewRound"));review.put("lines",List.of());
            orders().action(id(reverseDraft.get("id")),"review",review);
            assertEquals(new BigDecimal("0.00"),jdbc.queryForObject("SELECT weight FROM metal_storage_batch_slice WHERE id=?",BigDecimal.class,rawSlice));assertEquals(new BigDecimal("0.00"),jdbc.queryForObject("SELECT returned_weight FROM metal_storage_issue_allocation WHERE line_id=?",BigDecimal.class,issueLine));assertAllBalanced();
            status.setRollbackOnly();
        });
    }

    @Test @Order(6) void overReservedReviewCannotConsumeStockAndLeavesReservationBound(){
        login();tx.executeWithoutResult(status->{
            long stock=rawStock(),source=slice(stock,0),batch=id(createBatch(100).get("batchId")),execution=start(batch,1);
            var l=line("1000.00",100);l.put("stockId",String.valueOf(stock));l.put("stockSliceId",String.valueOf(source));l.put("sliceVersion",jdbc.queryForObject("SELECT version FROM metal_storage_batch_slice WHERE id=?",Integer.class,source));l.put("stockVersion",jdbc.queryForObject("SELECT version FROM metal_storage_stock WHERE id=?",Integer.class,stock));l.put("reservationLineId",UUID.randomUUID().toString());l.put("allocations",List.of(Map.of("ownerId","0","weight","1000.00","quantity",100)));
            var reserve=command();reserve.put("type","PRODUCTION_OUT");reserve.put("orderId",String.valueOf(ORDER));reserve.put("batchId",String.valueOf(batch));reserve.put("executionId",String.valueOf(execution));reserve.put("sessionId",UUID.randomUUID().toString());reserve.put("reservationVersion",0);reserve.put("lines",List.of(l));
            var held=reservations().replace(reserve);var body=document("PRODUCTION_OUT",StorageSupport.maps(held.get("lines")));body.put("orderId",String.valueOf(ORDER));body.put("batchId",String.valueOf(batch));body.put("executionId",String.valueOf(execution));body.put("sessionId",held.get("sessionId"));body.put("reservationVersion",held.get("version"));
            var created=orders().create(body);var submit=command();submit.put("version",created.get("version"));submit.put("reviewRound",created.get("reviewRound"));var pending=orders().action(id(created.get("id")),"submit",submit);
            var review=command();review.put("version",pending.get("version"));review.put("reviewRound",pending.get("reviewRound"));review.put("lines",List.of(Map.of("id",StorageSupport.maps(pending.get("lines")).get(0).get("id"),"actualNetWeight","1001.00","actualQuantity",100,"differenceReason","must exceed reserved amount")));
            assertThrows(ServiceException.class,()->orders().action(id(created.get("id")),"review",review));
            assertEquals("BOUND",jdbc.queryForObject("SELECT status FROM metal_storage_reservation_session WHERE session_id=?",String.class,held.get("sessionId")));
            assertEquals(new BigDecimal("1000.00"),jdbc.queryForObject("SELECT weight FROM metal_storage_batch_slice WHERE id=?",BigDecimal.class,source));assertAllBalanced();status.setRollbackOnly();
        });
    }

    @Test @Order(7) void migrationPreflightRejectsUnbalancedOwnershipBeforePersistentDdl(){
        tx.executeWithoutResult(status->{
            jdbc.update("UPDATE metal_storage_ownership SET weight=299 WHERE stock_id=7903 AND owner_id=0");
            var error=assertThrows(RuntimeException.class,()->jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>)connection->{try{execute(connection,MIGRATIONS.resolve("V82__production_batch_storage_slices.sql"));execute(connection,MIGRATIONS.resolve("V83__production_batch_transform.sql"));execute(connection,MIGRATIONS.resolve("V84__production_batch_reverse_permissions.sql"));execute(connection,MIGRATIONS.resolve("V85__production_batch_legacy_adoption.sql"));return null;}catch(Exception e){throw new IllegalStateException(e);}}));
            String messages="";for(Throwable e=error;e!=null;e=e.getCause())messages+=e.getMessage();assertTrue(messages.contains("chk_p2_stock_ownership_balanced"),messages);
            status.setRollbackOnly();
        });assertAllBalanced();
    }

    @Test @Order(8) void concurrentReservationsCannotOverbookTheSameSliceFromOldRepeatableReadSnapshots()throws Exception {
        login();long stock=tx.execute(status->{var l=line("1000.00",100);l.put("materialId",String.valueOf(MATERIAL));l.put("ownerId",String.valueOf(CUSTOMER));l.put("form","METAL");return id(StorageSupport.maps(post(document("RAW_IN",List.of(l))).get("lines")).get(0).get("stockId"));});long source=slice(stock,0);
        var pool=Executors.newFixedThreadPool(2);var barrier=new CyclicBarrier(2);
        try{
            Callable<Boolean> reserve=()->{login();try{return tx.execute(status->{assertEquals("REPEATABLE-READ",jdbc.queryForObject("SELECT @@transaction_isolation",String.class));jdbc.queryForObject("SELECT COUNT(*) FROM metal_storage_reservation WHERE stock_slice_id=?",Integer.class,source);try{barrier.await(10,TimeUnit.SECONDS);}catch(Exception e){throw new IllegalStateException(e);}reservations().replace(dispatchReservation(stock,source,"600.00",60));return true;});}catch(ServiceException expected){return false;}finally{SecurityContextHolder.clearContext();}};
            var a=pool.submit(reserve);var b=pool.submit(reserve);assertNotEquals(a.get(30,TimeUnit.SECONDS),b.get(30,TimeUnit.SECONDS));
            assertEquals(60,jdbc.queryForObject("SELECT SUM(quantity) FROM metal_storage_reservation WHERE stock_slice_id=?",Integer.class,source));assertAllBalanced();
        }finally{pool.shutdownNow();}
    }

    @Test @Order(9) void inventoryAdjustmentAndItsReversalMirrorTheExactSliceOwner(){
        login();tx.executeWithoutResult(status->{
            long stock=rawStock(),source=slice(stock,0);
            var l=line("10.00",1);l.put("stockId",String.valueOf(stock));l.put("stockSliceId",String.valueOf(source));l.put("ownerId","0");l.put("deltaWeight","10.00");l.put("deltaQuantity",1);l.put("reason","isolated adjustment");
            var body=document("ADJUSTMENT",List.of(l));body.put("reason","isolated adjustment");var adjusted=post(body);
            assertEquals(new BigDecimal("1010.00"),jdbc.queryForObject("SELECT weight FROM metal_storage_batch_slice WHERE id=?",BigDecimal.class,source));assertAllBalanced();
            var reverse=command();reverse.put("version",adjusted.get("version"));reverse.put("reviewRound",adjusted.get("reviewRound"));reverse.put("reviewerId","1");reverse.put("reason","isolated adjustment reversal");var pending=orders().action(id(adjusted.get("id")),"reverse",reverse);
            var review=command();review.put("version",pending.get("version"));review.put("reviewRound",pending.get("reviewRound"));review.put("lines",List.of());orders().action(id(pending.get("id")),"review",review);
            assertEquals(new BigDecimal("1000.00"),jdbc.queryForObject("SELECT weight FROM metal_storage_batch_slice WHERE id=?",BigDecimal.class,source));assertAllBalanced();status.setRollbackOnly();
        });
    }

    @Test @Order(10) void partialOutputSourceIsImmutableAndReturnCannotSpendAlreadyProducedMaterial(){
        login();tx.executeWithoutResult(status->{
            long stock=rawStock(),raw=slice(stock,0),batch=id(createBatch(100).get("batchId")),execution=start(batch,1);
            var issued=issue(batch,execution,stock,raw,"1000.00",100,0);long originalIssue=id(StorageSupport.maps(issued.get("lines")).get(0).get("id"));
            var output=line("300.00",30);output.put("productId",String.valueOf(PRODUCT));output.put("purity","99");var produced=document("SEMI_IN",List.of(output));produced.put("orderId",String.valueOf(ORDER));produced.put("batchId",String.valueOf(batch));produced.put("executionId",String.valueOf(execution));var result=post(produced);long outputStock=id(StorageSupport.maps(result.get("lines")).get(0).get("stockId"));
            String identity=jdbc.queryForObject("SELECT CAST(identity_snapshot AS CHAR) FROM metal_storage_stock WHERE id=?",String.class,outputStock);
            var origin=jdbc.queryForList("SELECT customer_weight,factory_weight FROM metal_production_execution_event WHERE execution_id=? AND event_type='OUTPUT'",execution);
            var tooMuch=line("800.00",80);tooMuch.put("stockId",String.valueOf(stock));tooMuch.put("stockSliceId",String.valueOf(raw));tooMuch.put("issueLineId",String.valueOf(originalIssue));var invalid=document("RAW_RETURN",List.of(tooMuch));invalid.put("orderId",String.valueOf(ORDER));invalid.put("batchId",String.valueOf(batch));invalid.put("executionId",String.valueOf(execution));
            assertThrows(ServiceException.class,()->post(invalid));assertEquals(new BigDecimal("0.00"),jdbc.queryForObject("SELECT net_weight FROM metal_storage_stock WHERE id=?",BigDecimal.class,stock));
            var returned=line("100.00",10);returned.put("stockId",String.valueOf(stock));returned.put("stockSliceId",String.valueOf(raw));returned.put("issueLineId",String.valueOf(originalIssue));var valid=document("RAW_RETURN",List.of(returned));valid.put("orderId",String.valueOf(ORDER));valid.put("batchId",String.valueOf(batch));valid.put("executionId",String.valueOf(execution));post(valid);
            assertEquals(identity,jdbc.queryForObject("SELECT CAST(identity_snapshot AS CHAR) FROM metal_storage_stock WHERE id=?",String.class,outputStock));assertEquals(origin,jdbc.queryForList("SELECT customer_weight,factory_weight FROM metal_production_execution_event WHERE execution_id=? AND event_type='OUTPUT'",execution));assertAllBalanced();status.setRollbackOnly();
        });
    }

    @Test @Order(11) void twoBoundDocumentsOnOneSliceRemainReviewableAfterTheFirstChangesItsVersion(){
        login();tx.executeWithoutResult(status->{
            var receipt=line("1000.00",100);receipt.put("materialId",String.valueOf(MATERIAL));receipt.put("ownerId",String.valueOf(CUSTOMER));receipt.put("form","METAL");long stock=id(StorageSupport.maps(post(document("RAW_IN",List.of(receipt))).get("lines")).get(0).get("stockId")),source=slice(stock,0);
            var firstHeld=reservations().replace(dispatchReservation(stock,source,"300.00",30));
            var secondHeld=reservations().replace(dispatchReservation(stock,source,"700.00",70));
            var first=document("RAW_OUT",StorageSupport.maps(firstHeld.get("lines")));first.put("customerId",String.valueOf(CUSTOMER));first.put("sessionId",firstHeld.get("sessionId"));first.put("reservationVersion",firstHeld.get("version"));
            var second=document("RAW_OUT",StorageSupport.maps(secondHeld.get("lines")));second.put("customerId",String.valueOf(CUSTOMER));second.put("sessionId",secondHeld.get("sessionId"));second.put("reservationVersion",secondHeld.get("version"));
            var firstPending=submit(first);var secondPending=submit(second);
            int prior=jdbc.queryForObject("SELECT version FROM metal_storage_batch_slice WHERE id=?",Integer.class,source);
            approve(firstPending);assertTrue(jdbc.queryForObject("SELECT version FROM metal_storage_batch_slice WHERE id=?",Integer.class,source)>prior);
            assertEquals("BOUND",jdbc.queryForObject("SELECT status FROM metal_storage_reservation_session WHERE session_id=?",String.class,secondHeld.get("sessionId")));
            approve(secondPending);
            assertEquals(new BigDecimal("0.00"),jdbc.queryForObject("SELECT weight FROM metal_storage_batch_slice WHERE id=?",BigDecimal.class,source));
            assertEquals("CONSUMED",jdbc.queryForObject("SELECT status FROM metal_storage_reservation_session WHERE session_id=?",String.class,secondHeld.get("sessionId")));assertAllBalanced();status.setRollbackOnly();
        });
    }

    @Test @Order(12) void reviewFailureAfterSliceWritesRollsBackPhysicalOwnershipSliceAndTaskTogether(){
        login();var receipt=line("1000.00",100);receipt.put("materialId",String.valueOf(MATERIAL));receipt.put("ownerId","0");receipt.put("form","METAL");
        var pending=tx.execute(status->submit(document("RAW_IN",List.of(receipt))));long document=id(pending.get("id"));
        var failure=spy(jdbc);doThrow(new IllegalStateException("P2 injected slice audit failure")).when(failure).update(startsWith("INSERT INTO metal_storage_batch_slice_entry"),any(Object[].class));
        var scope=scope();var broken=new StorageOrderService(failure,scope,new StorageLedgerService(failure,scope),new ProductionExecutionService(failure,scope),new StorageReservationService(failure,scope));
        var review=command();review.put("version",pending.get("version"));review.put("reviewRound",pending.get("reviewRound"));review.put("lines",List.of(Map.of("id",StorageSupport.maps(pending.get("lines")).get(0).get("id"),"actualNetWeight","1000.00","actualQuantity",100)));
        assertThrows(IllegalStateException.class,()->tx.execute(status->broken.action(document,"review",review)));
        assertEquals("PENDING_REVIEW",jdbc.queryForObject("SELECT status FROM metal_storage_document WHERE id=?",String.class,document));
        assertEquals(pending.get("version"),jdbc.queryForObject("SELECT version FROM metal_storage_document WHERE id=?",Integer.class,document));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM metal_storage_event WHERE document_id=?",Integer.class,document));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM metal_storage_stock WHERE origin_document_id=?",Integer.class,document));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM metal_storage_operation WHERE request_id=?",Integer.class,review.get("requestId")));
        assertEquals("OPEN",jdbc.queryForObject("SELECT status FROM metal_storage_review_task WHERE document_id=?",String.class,document));assertAllBalanced();
    }

    ProductionBatchTransformService transforms(){var s=scope();var e=new ProductionExecutionService(jdbc,s);return new ProductionBatchTransformService(jdbc,s,new ProductionBatchService(jdbc,s,e),e);}
    ProductionBatchMaterialService materials(){return new ProductionBatchMaterialService(jdbc);}
    int batchVersion(long batch){return jdbc.queryForObject("SELECT version FROM metal_production_batch WHERE id=?",Integer.class,batch);}
    long output(long batch,long execution,String weight,int quantity,int step){
        var l=line(weight,quantity);l.put("productId",String.valueOf(PRODUCT));l.put("purity","99");var body=document(step==3?"PRODUCT_IN":"SEMI_IN",List.of(l));body.put("orderId",String.valueOf(ORDER));body.put("batchId",String.valueOf(batch));body.put("executionId",String.valueOf(execution));return id(StorageSupport.maps(post(body).get("lines")).get(0).get("stockId"));
    }
    Map<String,Object> stockPart(long batch,String weight,int quantity){
        var sl=materials().stockContext(F,batch).get(0);var a=new LinkedHashMap<String,Object>();
        for(String key:List.of("stockId","stockSliceId","stockVersion","sliceVersion"))a.put(key,sl.get(key));
        a.put("netWeight",weight);a.put("quantity",quantity);a.put("allocationBasis","CONFIRMED_BALANCE");return a;
    }
    Map<String,Object> splitCommand(long batch,String mode,List<Map<String,Object>> results){var b=command();b.put("sourceBatchId",String.valueOf(batch));b.put("sourceBatchVersion",batchVersion(batch));b.put("mode",mode);b.put("reason","P3 isolated exact allocation");b.put("results",results);return b;}
    Map<String,Object> stockResult(String key,int plan,Map<String,Object> allocation){var r=new LinkedHashMap<String,Object>();r.put("clientKey",key);r.put("plannedQuantity",plan);r.put("kind","COMPLETED_STOCK");r.put("stockAllocations",List.of(allocation));return r;}
    List<Map<String,Object>> planSplit(long batch){var body=splitCommand(batch,"PLAN_SPLIT",List.of(new LinkedHashMap<>(Map.of("clientKey","30","kind","PLAN","plannedQuantity",30)),new LinkedHashMap<>(Map.of("clientKey","70","kind","PLAN","plannedQuantity",70))));return StorageSupport.maps(transforms().split(body).get("results"));}
    List<Map<String,Object>> completeFirstThenSplit(){long batch=id(createBatch(100).get("batchId")),execution=start(batch,1),stock=rawStock();issue(batch,execution,stock,slice(stock,0),"1000.00",100,0);output(batch,execution,"1000.00",100,1);close(execution);var body=splitCommand(batch,"STOCK_SPLIT",List.of(stockResult("30",30,stockPart(batch,"300.00",30)),stockResult("70",70,stockPart(batch,"700.00",70))));return StorageSupport.maps(transforms().split(body).get("results"));}
    Map<String,Object> mergeSource(long batch,String weight,int quantity){var m=new LinkedHashMap<String,Object>();m.put("batchId",String.valueOf(batch));m.put("version",batchVersion(batch));m.put("stockAllocations",List.of(stockPart(batch,weight,quantity)));return m;}
    Map<String,Object> mergeCommand(String mode,List<Map<String,Object>> sources){var b=command();b.put("mode",mode);b.put("reason","P3 isolated merge");b.put("sources",sources);return b;}
    Map<String,Object> counts(){var result=new LinkedHashMap<String,Object>();for(String table:List.of("metal_production_batch","metal_production_execution","metal_production_execution_event","metal_production_execution_operation","metal_storage_event","metal_storage_entry","metal_storage_debt","metal_storage_batch_slice","metal_storage_batch_slice_entry","metal_production_material_source","metal_production_material_allocation","metal_production_wip_transfer","metal_production_batch_edge"))result.put(table,jdbc.queryForObject("SELECT COUNT(*) FROM "+table,Long.class));return result;}

    @Test @Order(20) void planSplitIsReadOnlyInPreviewAndIdempotentWithoutInventingStock(){
        login();tx.executeWithoutResult(status->{long parent=id(createBatch(100).get("batchId"));var body=splitCommand(parent,"PLAN_SPLIT",List.of(new LinkedHashMap<>(Map.of("clientKey","30","kind","PLAN","plannedQuantity",30)),new LinkedHashMap<>(Map.of("clientKey","70","kind","PLAN","plannedQuantity",70))));var before=counts();assertEquals(true,transforms().splitPreview(body).get("allowed"));assertEquals(before,counts());var result=transforms().split(body);assertEquals(JSON.parseObject(JSON.toJSONString(result,com.alibaba.fastjson2.JSONWriter.Feature.WriteMapNullValue)),transforms().split(body));assertEquals("SPLIT",jdbc.queryForObject("SELECT lifecycle FROM metal_production_batch WHERE id=?",String.class,parent));assertEquals(before.get("metal_storage_event"),counts().get("metal_storage_event"));assertEquals(before.get("metal_production_execution_event"),counts().get("metal_production_execution_event"));body.put("reason","different intent");assertThrows(ServiceException.class,()->transforms().split(body));assertAllBalanced();status.setRollbackOnly();});
    }

    @Test @Order(21) void completed30AndWip70RunIndependentlyThenMergeAndFinish100(){
        login();tx.executeWithoutResult(status->{
            long parent=id(createBatch(100).get("batchId")),original=start(parent,1),raw=rawStock();issue(parent,original,raw,slice(raw,0),"1000.00",100,0);long firstOutput=output(parent,original,"300.00",30,1);
            var historicalOutput=jdbc.queryForList("SELECT * FROM metal_production_execution_event WHERE execution_id=? AND event_type='OUTPUT'",original);
            var source=materials().wipContext(F,original).get(0);var wip=new LinkedHashMap<String,Object>();wip.put("sourceAllocationId",source.get("sourceAllocationId"));wip.put("netWeight","700.00");wip.put("quantity",70);wip.put("allocationBasis","CONFIRMED_BALANCE");
            var carried=new LinkedHashMap<String,Object>();carried.put("clientKey","70");carried.put("kind","WIP");carried.put("plannedQuantity",70);carried.put("processorId","1");carried.put("wipAllocations",List.of(wip));
            var request=splitCommand(parent,"PARTIAL_COMPLETION_WITH_WIP",List.of(stockResult("30",30,stockPart(parent,"300.00",30)),carried));request.put("sourceExecutionId",String.valueOf(original));request.put("sourceExecutionVersion",jdbc.queryForObject("SELECT version FROM metal_production_execution WHERE id=?",Integer.class,original));
            var before=counts();assertEquals(true,transforms().splitPreview(request).get("allowed"));assertEquals(before,counts());var split=transforms().split(request);assertEquals(JSON.parseObject(JSON.toJSONString(split,com.alibaba.fastjson2.JSONWriter.Feature.WriteMapNullValue)),transforms().split(request));var children=StorageSupport.maps(split.get("results"));long a=id(children.get(0).get("batchId")),b=id(children.get(1).get("batchId")),carry=id(children.get(1).get("executionId"));
            assertEquals("SPLIT_TRANSFERRED",jdbc.queryForObject("SELECT status FROM metal_production_execution WHERE id=?",String.class,original));assertEquals(new BigDecimal("0.00"),jdbc.queryForObject("SELECT COALESCE(loss_weight,0) FROM metal_production_execution WHERE id=?",BigDecimal.class,original));assertEquals(new BigDecimal("700.00"),jdbc.queryForObject("SELECT carry_out_weight FROM metal_production_execution WHERE id=?",BigDecimal.class,original));assertEquals(new BigDecimal("700.00"),jdbc.queryForObject("SELECT carry_in_weight FROM metal_production_execution WHERE id=?",BigDecimal.class,carry));assertEquals(new BigDecimal("0.00"),jdbc.queryForObject("SELECT input_weight FROM metal_production_execution WHERE id=?",BigDecimal.class,carry));assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM metal_production_execution_event WHERE execution_id IN (?,?)",Integer.class,original,carry));assertEquals("700.00",StorageSupport.maps(batches().detail(b,F).get("executions")).get(0).get("carryInWeight"));assertEquals("700.00",StorageSupport.maps(batches().detail(parent,F).get("executions")).get(0).get("carryOutWeight"));var partialReport=executions().report(ORDER,F);var partialTotals=(Map<?,?>)partialReport.get("orderTotals");assertEquals("700.00",partialTotals.get("inProcessWeight"));assertEquals("0.00",partialTotals.get("lossWeight"));assertEquals("0.00",partialTotals.get("balanceDifferenceWeight"));
            long second30=start(a,2);issue(a,second30,firstOutput,slice(firstOutput,a),"300.00",30,CUSTOMER);long stock30=output(a,second30,"300.00",30,2);close(second30);assertEquals("OPEN",jdbc.queryForObject("SELECT status FROM metal_production_execution WHERE id=?",String.class,carry));assertThrows(ServiceException.class,()->start(b,2));
            long first70=output(b,carry,"700.00",70,1);close(carry);long second70=start(b,2);issue(b,second70,first70,slice(first70,b),"700.00",70,CUSTOMER);long stock70=output(b,second70,"700.00",70,2);close(second70);
            var mergeBody=mergeCommand("FULL_MERGE",List.of(mergeSource(a,"300.00",30),mergeSource(b,"700.00",70)));var prior=counts();assertEquals(true,transforms().mergePreview(mergeBody).get("allowed"));assertEquals(prior,counts());var merged=transforms().merge(mergeBody);assertEquals(JSON.parseObject(JSON.toJSONString(merged,com.alibaba.fastjson2.JSONWriter.Feature.WriteMapNullValue)),transforms().merge(mergeBody));long target=id(merged.get("targetBatchId"));assertEquals(2,materials().stockContext(F,target).size());assertEquals(prior.get("metal_storage_event"),counts().get("metal_storage_event"));assertEquals(prior.get("metal_production_execution_event"),counts().get("metal_production_execution_event"));
            long third=start(target,3);issue(target,third,stock30,slice(stock30,target),"300.00",30,CUSTOMER);issue(target,third,stock70,slice(stock70,target),"700.00",70,CUSTOMER);output(target,third,"1000.00",100,3);close(third);
            var finish=command();finish.put("version",batchVersion(target));finish.put("reason","P3 full chain verified");assertEquals("COMPLETED",batches().complete(target,finish).get("lifecycle"));var done=command();done.put("version",jdbc.queryForObject("SELECT version FROM metal_production_order WHERE id=?",Integer.class,ORDER));assertEquals("COMPLETED",executions().complete(ORDER,done).get("status"));
            assertEquals(historicalOutput,jdbc.queryForList("SELECT * FROM metal_production_execution_event WHERE execution_id=? AND event_type='OUTPUT'",original));assertEquals(new BigDecimal("1000.00"),jdbc.queryForObject("SELECT SUM(remaining_weight) FROM metal_storage_debt WHERE work_order_id=?",BigDecimal.class,ORDER));assertEquals(100L,jdbc.queryForObject("SELECT SUM(e.quantity) FROM metal_production_execution_event e JOIN metal_production_execution x ON x.id=e.execution_id WHERE x.order_step_id=98011 AND e.event_type='OUTPUT' AND e.reversed=0",Long.class));var finalReport=executions().report(ORDER,F);var finalTotals=(Map<?,?>)finalReport.get("orderTotals");assertEquals("0.00",finalTotals.get("inProcessWeight"));assertEquals("0.00",finalTotals.get("balanceDifferenceWeight"));assertAllBalanced();status.setRollbackOnly();
        });
    }

    @Test @Order(22) void sameStockSplitsThenPartialMergeCreatesExplicitRemaining50(){
        login();tx.executeWithoutResult(status->{var children=completeFirstThenSplit();long a=id(children.get(0).get("batchId")),b=id(children.get(1).get("batchId"));var sa=materials().stockContext(F,a).get(0);var sb=materials().stockContext(F,b).get(0);assertEquals(sa.get("stockId"),sb.get("stockId"));assertNotEquals(sa.get("stockSliceId"),sb.get("stockSliceId"));var input70=mergeSource(b,"200.00",20);input70.put("plannedQuantityForMerge",20);var body=mergeCommand("PARTIAL_MERGE",List.of(mergeSource(a,"300.00",30),input70));var before=counts();var preview=transforms().mergePreview(body);assertEquals(before,counts());assertEquals(50L,((Number)StorageSupport.maps(preview.get("remainingResults")).get(0).get("quantity")).longValue());var merged=transforms().merge(body);long target=id(merged.get("targetBatchId")),remaining=id(StorageSupport.maps(merged.get("remainingResults")).get(0).get("batchId"));assertEquals(50,jdbc.queryForObject("SELECT planned_quantity FROM metal_production_batch WHERE id=?",Integer.class,target));assertEquals(50,jdbc.queryForObject("SELECT planned_quantity FROM metal_production_batch WHERE id=?",Integer.class,remaining));assertEquals("SPLIT",jdbc.queryForObject("SELECT lifecycle FROM metal_production_batch WHERE id=?",String.class,b));assertEquals(new BigDecimal("500.00"),materials().stockContext(F,target).get(0).get("netWeight") instanceof BigDecimal v?v:new BigDecimal(materials().stockContext(F,target).get(0).get("netWeight").toString()));assertEquals(before.get("metal_storage_event"),counts().get("metal_storage_event"));assertAllBalanced();status.setRollbackOnly();});
    }

    @Test @Order(23) void staleVersionReservationAndDifferentStageRejectWithoutPartialResults(){
        login();tx.executeWithoutResult(status->{var children=completeFirstThenSplit();long a=id(children.get(0).get("batchId")),b=id(children.get(1).get("batchId"));var before=counts();var stale=mergeCommand("FULL_MERGE",List.of(mergeSource(a,"300.00",30),mergeSource(b,"700.00",70)));var staleSources=StorageSupport.maps(stale.get("sources"));staleSources.get(0).put("version",batchVersion(a)+1);stale.put("sources",staleSources);assertThrows(ServiceException.class,()->transforms().merge(stale));assertEquals(before,counts());var sl=materials().stockContext(F,a).get(0);var reserve=dispatchReservation(id(sl.get("stockId")),id(sl.get("stockSliceId")),"300.00",30);reserve.put("type","SEMI_OUT");reservations().replace(reserve);var blocked=mergeCommand("FULL_MERGE",List.of(mergeSource(a,"300.00",30),mergeSource(b,"700.00",70)));var reservedCounts=counts();assertThrows(ServiceException.class,()->transforms().merge(blocked));assertEquals(reservedCounts,counts());var release=command();release.put("reservationVersion",1);reservations().change(reserve.get("sessionId").toString(),"release",release);long e=start(a,2);issue(a,e,id(sl.get("stockId")),id(sl.get("stockSliceId")),"300.00",30,CUSTOMER);output(a,e,"300.00",30,2);close(e);var mismatch=mergeCommand("FULL_MERGE",List.of(mergeSource(a,"300.00",30),mergeSource(b,"700.00",70)));var prior=counts();assertThrows(ServiceException.class,()->transforms().merge(mismatch));assertEquals(prior,counts());assertAllBalanced();status.setRollbackOnly();});
    }

    @Test @Order(24) void carriedUnprocessedReturnRequiresEntitlementAndPreservesOldOutput(){
        login();tx.executeWithoutResult(status->{
            long parent=id(createBatch(100).get("batchId")),original=start(parent,1),raw=rawStock();var issued=issue(parent,original,raw,slice(raw,0),"1000.00",100,0);long issueLine=id(StorageSupport.maps(issued.get("lines")).get(0).get("id"));output(parent,original,"300.00",30,1);var oldOutput=jdbc.queryForList("SELECT * FROM metal_production_execution_event WHERE execution_id=? AND event_type='OUTPUT'",original);
            var source=materials().wipContext(F,original).get(0);var wip=new LinkedHashMap<String,Object>();wip.put("sourceAllocationId",source.get("sourceAllocationId"));wip.put("netWeight","700.00");wip.put("quantity",70);wip.put("allocationBasis","CONFIRMED_BALANCE");wip.put("returnableWeight","20.00");wip.put("returnableQuantity",2);
            var carried=new LinkedHashMap<String,Object>();carried.put("clientKey","70");carried.put("kind","WIP");carried.put("plannedQuantity",70);carried.put("processorId","1");carried.put("wipAllocations",List.of(wip));var body=splitCommand(parent,"PARTIAL_COMPLETION_WITH_WIP",List.of(stockResult("30",30,stockPart(parent,"300.00",30)),carried));body.put("sourceExecutionId",String.valueOf(original));body.put("sourceExecutionVersion",jdbc.queryForObject("SELECT version FROM metal_production_execution WHERE id=?",Integer.class,original));var children=StorageSupport.maps(transforms().split(body).get("results"));long batch=id(children.get(1).get("batchId")),execution=id(children.get(1).get("executionId"));
            var current=materials().wipContext(F,execution).get(0);assertEquals(new BigDecimal("20.00"),new BigDecimal(current.get("returnableWeight").toString()));assertTrue(StorageSupport.maps(orders().options(F,execution,"RAW_RETURN",null,batch).get("issueLines")).stream().anyMatch(r->String.valueOf(current.get("carryAllocationId")).equals(String.valueOf(r.get("carryAllocationId")))));
            var returned=line("20.00",2);returned.put("stockId",String.valueOf(raw));returned.put("stockSliceId",String.valueOf(slice(raw,0)));returned.put("issueLineId",String.valueOf(issueLine));returned.put("carryAllocationId",current.get("carryAllocationId"));returned.put("issueAllocationId",current.get("issueAllocationId"));var doc=document("RAW_RETURN",List.of(returned));doc.put("orderId",String.valueOf(ORDER));doc.put("batchId",String.valueOf(batch));doc.put("executionId",String.valueOf(execution));var result=post(doc);
            assertEquals(new BigDecimal("20.00"),jdbc.queryForObject("SELECT returned_weight FROM metal_storage_issue_allocation WHERE line_id=?",BigDecimal.class,issueLine));assertEquals(new BigDecimal("680.00"),new BigDecimal(materials().remaining(execution).get("weight").toString()));assertEquals(oldOutput,jdbc.queryForList("SELECT * FROM metal_production_execution_event WHERE execution_id=? AND event_type='OUTPUT'",original));
            var excess=line("10.00",1);excess.putAll(returned);excess.put("netWeight","10.00");excess.put("quantity",1);var excessive=document("RAW_RETURN",List.of(excess));excessive.put("orderId",String.valueOf(ORDER));excessive.put("batchId",String.valueOf(batch));excessive.put("executionId",String.valueOf(execution));assertThrows(ServiceException.class,()->post(excessive));
            var reverse=command();reverse.put("version",result.get("version"));reverse.put("reviewRound",result.get("reviewRound"));reverse.put("reviewerId","1");reverse.put("reason","P3 isolated carry return reversal");var draft=orders().action(id(result.get("id")),"reverse",reverse);var review=command();review.put("version",draft.get("version"));review.put("reviewRound",draft.get("reviewRound"));review.put("lines",List.of());orders().action(id(draft.get("id")),"review",review);
            assertEquals(new BigDecimal("700.00"),new BigDecimal(materials().remaining(execution).get("weight").toString()));assertEquals(new BigDecimal("20.00"),new BigDecimal(materials().wipContext(F,execution).get(0).get("returnableWeight").toString()));assertEquals(new BigDecimal("0.00"),jdbc.queryForObject("SELECT returned_weight FROM metal_storage_issue_allocation WHERE line_id=?",BigDecimal.class,issueLine));assertAllBalanced();status.setRollbackOnly();
        });
    }

    @Test @Order(25) void mixedSourceSplitConsumesChosenContributionRatherThanWholeStockRatio(){
        login();tx.executeWithoutResult(status->{
            long parent=id(createBatch(100).get("batchId")),e=start(parent,1);long factoryRaw=rawStock();var receipt=line("400.00",40);receipt.put("materialId",String.valueOf(MATERIAL));receipt.put("ownerId",String.valueOf(CUSTOMER));receipt.put("form","METAL");long customerRaw=id(StorageSupport.maps(post(document("RAW_IN",List.of(receipt))).get("lines")).get(0).get("stockId"));issue(parent,e,customerRaw,slice(customerRaw,0),"400.00",40,CUSTOMER);issue(parent,e,factoryRaw,slice(factoryRaw,0),"600.00",60,0);output(parent,e,"1000.00",100,1);close(e);
            var ctx=materials().stockContext(F,parent).get(0);var sources=StorageSupport.maps(ctx.get("sourceAllocations"));var customer=sources.stream().filter(s->"CUSTOMER".equals(s.get("sourceKind"))).findFirst().orElseThrow();var factory=sources.stream().filter(s->"FACTORY".equals(s.get("sourceKind"))).findFirst().orElseThrow();var a=stockPart(parent,"300.00",30);a.put("sourceAllocations",List.of(Map.of("sourceAllocationId",customer.get("sourceAllocationId"),"currentOwnerId",String.valueOf(CUSTOMER),"netWeight","300.00","quantity",30)));a.put("ownerAllocations",List.of(Map.of("ownerId",String.valueOf(CUSTOMER),"netWeight","300.00","quantity",30)));var b=stockPart(parent,"700.00",70);b.put("sourceAllocations",List.of(Map.of("sourceAllocationId",customer.get("sourceAllocationId"),"netWeight","100.00","quantity",10),Map.of("sourceAllocationId",factory.get("sourceAllocationId"),"netWeight","600.00","quantity",60)));b.put("ownerAllocations",List.of(Map.of("ownerId",String.valueOf(CUSTOMER),"netWeight","700.00","quantity",70)));
            var bad=splitCommand(parent,"STOCK_SPLIT",List.of(stockResult("30",30,stockPart(parent,"300.00",30)),stockResult("70",70,stockPart(parent,"700.00",70))));var before=counts();assertThrows(ServiceException.class,()->transforms().splitPreview(bad));assertEquals(before,counts());var split=transforms().split(splitCommand(parent,"STOCK_SPLIT",List.of(stockResult("30",30,a),stockResult("70",70,b))));var children=StorageSupport.maps(split.get("results"));long child=id(children.get(0).get("batchId")),next=start(child,2);var stock=materials().stockContext(F,child).get(0);issue(child,next,id(stock.get("stockId")),id(stock.get("stockSliceId")),"300.00",30,CUSTOMER);long out=output(child,next,"300.00",30,2);var source=jdbc.queryForMap("SELECT customer_weight,factory_weight FROM metal_production_execution_event WHERE execution_id=? AND stock_id=? AND event_type='OUTPUT'",next,out);assertEquals(new BigDecimal("300.00"),source.get("customer_weight"));assertEquals(new BigDecimal("0.00"),source.get("factory_weight"));assertAllBalanced();status.setRollbackOnly();
        });
    }

    @Test @Order(26) void failureAfterIdentityAndSourceMovesRollsBackEntireTransform(){
        login();tx.executeWithoutResult(status->{
            long parent=id(createBatch(100).get("batchId")),e=start(parent,1),raw=rawStock();issue(parent,e,raw,slice(raw,0),"1000.00",100,0);output(parent,e,"1000.00",100,1);close(e);var body=splitCommand(parent,"STOCK_SPLIT",List.of(stockResult("30",30,stockPart(parent,"300.00",30)),stockResult("70",70,stockPart(parent,"700.00",70))));var before=counts();var original=jdbc.queryForList("SELECT * FROM metal_production_material_source WHERE factory_id=? ORDER BY id",F);
            var faultJdbc=new JdbcTemplate(jdbc.getDataSource()){@Override public int update(String sql,Object...args){if(sql.startsWith("INSERT INTO metal_production_batch_edge"))throw new IllegalStateException("P3 fault after identity transfer");return super.update(sql,args);}};var scope=scope();var exec=new ProductionExecutionService(faultJdbc,scope);var failing=new ProductionBatchTransformService(faultJdbc,scope,new ProductionBatchService(faultJdbc,scope,exec),exec);var nested=new TransactionTemplate(tx.getTransactionManager());nested.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_NESTED);assertThrows(IllegalStateException.class,()->nested.execute(s->{failing.split(body);return null;}));assertEquals(before,counts());assertEquals(original,jdbc.queryForList("SELECT * FROM metal_production_material_source WHERE factory_id=? ORDER BY id",F));assertEquals("ACTIVE",jdbc.queryForObject("SELECT lifecycle FROM metal_production_batch WHERE id=?",String.class,parent));assertAllBalanced();status.setRollbackOnly();
        });
    }

    @Test @Order(27) void missingPostedAcceptanceAndUnauthorizedTransformAreRejected(){
        login();tx.executeWithoutResult(status->{var children=completeFirstThenSplit();long a=id(children.get(0).get("batchId")),b=id(children.get(1).get("batchId"));var body=mergeCommand("FULL_MERGE",List.of(mergeSource(a,"300.00",30),mergeSource(b,"700.00",70)));jdbc.update("UPDATE metal_storage_document SET status='DRAFT' WHERE id=(SELECT origin_document_id FROM metal_storage_stock WHERE id=?)",id(materials().stockContext(F,a).get(0).get("stockId")));var before=counts();assertThrows(ServiceException.class,()->transforms().mergePreview(body));assertThrows(ServiceException.class,()->transforms().merge(body));assertEquals(before,counts());var scope=scope();when(scope.isAdmin()).thenReturn(false);var user=new SysUser();user.setUserId(2L);user.setUserName("p3-no-permission");user.setFactoryId(F);var actor=new LoginUser(2L,1L,user,Set.of());SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(actor,null,actor.getAuthorities()));var exec=new ProductionExecutionService(jdbc,scope);var service=new ProductionBatchTransformService(jdbc,scope,new ProductionBatchService(jdbc,scope,exec),exec);assertThrows(ServiceException.class,()->service.merge(body));assertEquals(before,counts());status.setRollbackOnly();});
    }

    @Test @Order(28) void weightStageSplitsPlanWithoutInventingActualPieceCount(){
        login();tx.executeWithoutResult(status->{jdbc.update("UPDATE metal_production_order_step SET measurement_mode='WEIGHT' WHERE item_id=?",ITEM);long parent=id(createBatch(100).get("batchId")),e=start(parent,1),raw=rawStock();issue(parent,e,raw,slice(raw,0),"1000.00",100,0);output(parent,e,"1000.00",0,1);close(e);assertEquals(0L,((Number)materials().remaining(e).get("quantity")).longValue());var body=splitCommand(parent,"STOCK_SPLIT",List.of(stockResult("30",30,stockPart(parent,"300.00",0)),stockResult("70",70,stockPart(parent,"700.00",0))));var result=transforms().split(body);for(var child:StorageSupport.maps(result.get("results"))){var sl=materials().stockContext(F,id(child.get("batchId"))).get(0);assertEquals(0L,((Number)sl.get("quantity")).longValue());assertEquals("WEIGHT",sl.get("measurementMode"));}assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM metal_production_batch_edge WHERE source_batch_id=? AND quantity IS NULL AND measurement_mode='WEIGHT'",Integer.class,parent));assertAllBalanced();status.setRollbackOnly();});
    }

    @Test @Order(29) void confirmedTwoPieceLossMergesOnly98WhileKeeping100Target(){
        login();tx.executeWithoutResult(status->{var children=completeFirstThenSplit();var sources=new ArrayList<Map<String,Object>>();for(var child:children){long batch=id(child.get("batchId"));int q=((Number)child.get("plannedQuantity")).intValue();var stock=materials().stockContext(F,batch).get(0);long e=start(batch,2);issue(batch,e,id(stock.get("stockId")),id(stock.get("stockSliceId")),q==30?"300.00":"700.00",q,CUSTOMER);output(batch,e,q==30?"300.00":"680.00",q==30?30:68,2);var close=command();close.put("version",jdbc.queryForObject("SELECT version FROM metal_production_execution WHERE id=?",Integer.class,e));close.put("physicalChecked",true);close.put("reason",q==30?"全部产出验收":"实物核实报废2件20g，生产目标缺口保留");executions().close(e,close);assertEquals("0.00",materials().remaining(e).get("weight"));assertEquals(0L,((Number)materials().remaining(e).get("quantity")).longValue());sources.add(mergeSource(batch,q==30?"300.00":"680.00",q==30?30:68));}var merged=transforms().merge(mergeCommand("FULL_MERGE",sources));long target=id(merged.get("targetBatchId"));assertEquals(100,jdbc.queryForObject("SELECT planned_quantity FROM metal_production_batch WHERE id=?",Integer.class,target));assertEquals(98L,jdbc.queryForObject("SELECT SUM(quantity) FROM metal_storage_batch_slice WHERE batch_id=?",Long.class,target));assertEquals(new BigDecimal("20.00"),jdbc.queryForObject("SELECT SUM(weight) FROM metal_production_material_allocation WHERE purpose='LOSS' AND factory_id=?",BigDecimal.class,F));var complete=command();complete.put("version",batchVersion(target));complete.put("reason","不能把98件伪装100完工");assertThrows(ServiceException.class,()->batches().complete(target,complete));assertAllBalanced();status.setRollbackOnly();});
    }

    @Test @Order(30) void returningExitedProductionSourceCreatesResidualAtOriginalStageAndReversalCancelsIt(){
        login();tx.executeWithoutResult(status->{
            long parent=id(createBatch(100).get("batchId")),first=start(parent,1),raw=rawStock();issue(parent,first,raw,slice(raw,0),"1000.00",100,0);long intermediate=output(parent,first,"1000.00",100,1);close(first);long second=start(parent,2);var issued=issue(parent,second,intermediate,slice(intermediate,parent),"1000.00",100,CUSTOMER);long originalLine=id(StorageSupport.maps(issued.get("lines")).get(0).get("id"));output(parent,second,"300.00",30,2);
            var source=materials().wipContext(F,second).get(0);var wip=new LinkedHashMap<String,Object>();wip.put("sourceAllocationId",source.get("sourceAllocationId"));wip.put("netWeight","700.00");wip.put("quantity",70);wip.put("allocationBasis","CONFIRMED_BALANCE");wip.put("returnableWeight","20.00");wip.put("returnableQuantity",2);var remainder=new LinkedHashMap<String,Object>();remainder.put("clientKey","70");remainder.put("kind","WIP");remainder.put("plannedQuantity",70);remainder.put("processorId","1");remainder.put("wipAllocations",List.of(wip));var body=splitCommand(parent,"PARTIAL_COMPLETION_WITH_WIP",List.of(stockResult("30",30,stockPart(parent,"300.00",30)),remainder));body.put("sourceExecutionId",String.valueOf(second));body.put("sourceExecutionVersion",jdbc.queryForObject("SELECT version FROM metal_production_execution WHERE id=?",Integer.class,second));var children=StorageSupport.maps(transforms().split(body).get("results"));long batch=id(children.get(1).get("batchId")),execution=id(children.get(1).get("executionId"));var carry=materials().wipContext(F,execution).get(0);assertEquals(String.valueOf(originalLine),carry.get("issueLineId"));
            var line=line("20.00",2);line.put("stockId",String.valueOf(intermediate));line.put("stockSliceId",String.valueOf(slice(intermediate,parent)));line.put("issueLineId",String.valueOf(originalLine));line.put("carryAllocationId",carry.get("carryAllocationId"));line.put("issueAllocationId",carry.get("issueAllocationId"));var doc=document("RAW_RETURN",List.of(line));doc.put("orderId",String.valueOf(ORDER));doc.put("batchId",String.valueOf(batch));doc.put("executionId",String.valueOf(execution));var result=post(doc);var returned=StorageSupport.maps(result.get("lines")).get(0);var posted=(Map<?,?>)returned.get("posted");long residual=id(posted.get("residualBatchId"));var identity=jdbc.queryForMap("SELECT lifecycle,origin_action,planned_quantity,CAST(completed_step_ids AS CHAR) completed FROM metal_production_batch WHERE id=?",residual);assertEquals("ACTIVE",identity.get("lifecycle"));assertEquals("RETURN_RESIDUAL",identity.get("origin_action"));assertNull(identity.get("planned_quantity"));assertEquals(List.of("98011"),JSON.parseArray(identity.get("completed").toString(),String.class));assertEquals("SPLIT",jdbc.queryForObject("SELECT lifecycle FROM metal_production_batch WHERE id=?",String.class,parent));assertEquals(new BigDecimal("20.00"),jdbc.queryForObject("SELECT weight FROM metal_storage_batch_slice WHERE batch_id=?",BigDecimal.class,residual));assertEquals("680.00",materials().remaining(execution).get("weight"));assertAllBalanced();
            var reverse=command();reverse.put("version",result.get("version"));reverse.put("reviewRound",result.get("reviewRound"));reverse.put("reviewerId","1");reverse.put("reason","仅冲销隔离余料返回");var draft=orders().action(id(result.get("id")),"reverse",reverse);var review=command();review.put("version",draft.get("version"));review.put("reviewRound",draft.get("reviewRound"));review.put("lines",List.of());orders().action(id(draft.get("id")),"review",review);assertEquals("CANCELLED",jdbc.queryForObject("SELECT lifecycle FROM metal_production_batch WHERE id=?",String.class,residual));assertEquals("SPLIT",jdbc.queryForObject("SELECT lifecycle FROM metal_production_batch WHERE id=?",String.class,parent));assertEquals("700.00",materials().remaining(execution).get("weight"));assertAllBalanced();status.setRollbackOnly();
        });
    }

    @Test @Order(31) void mergedBatchCanSplitAgainOnlyWithExplicitSourceContributions(){
        login();tx.executeWithoutResult(status->{var children=completeFirstThenSplit();long a=id(children.get(0).get("batchId")),b=id(children.get(1).get("batchId"));long merged=id(transforms().merge(mergeCommand("FULL_MERGE",List.of(mergeSource(a,"300.00",30),mergeSource(b,"700.00",70)))).get("targetBatchId"));var ctx=materials().stockContext(F,merged).get(0);var sources=StorageSupport.maps(ctx.get("sourceAllocations"));assertEquals(2,sources.size());var first=sources.get(0);var second=sources.get(1);var ten=stockPart(merged,"100.00",10);var ninety=stockPart(merged,"900.00",90);var missing=splitCommand(merged,"STOCK_SPLIT",List.of(stockResult("10",10,ten),stockResult("90",90,ninety)));var before=counts();assertThrows(ServiceException.class,()->transforms().splitPreview(missing));assertEquals(before,counts());ten.put("sourceAllocations",List.of(Map.of("sourceAllocationId",first.get("sourceAllocationId"),"netWeight","100.00","quantity",10)));ninety.put("sourceAllocations",List.of(Map.of("sourceAllocationId",first.get("sourceAllocationId"),"netWeight","200.00","quantity",20),Map.of("sourceAllocationId",second.get("sourceAllocationId"),"netWeight","700.00","quantity",70)));var split=transforms().split(splitCommand(merged,"STOCK_SPLIT",List.of(stockResult("10",10,ten),stockResult("90",90,ninety))));var results=StorageSupport.maps(split.get("results"));assertEquals(1,StorageSupport.maps(materials().stockContext(F,id(results.get(0).get("batchId"))).get(0).get("sourceAllocations")).size());assertEquals(2,StorageSupport.maps(materials().stockContext(F,id(results.get(1).get("batchId"))).get(0).get("sourceAllocations")).size());assertEquals(before.get("metal_storage_event"),counts().get("metal_storage_event"));assertAllBalanced();status.setRollbackOnly();});
    }

    ProductionBatchReverseService reversals(){return new ProductionBatchReverseService(jdbc,scope());}
    ProductionBatchTraceService traces(){return new ProductionBatchTraceService(jdbc,scope());}
    Map<String,Object> reverseCommand(long operation){var ctx=reversals().context(operation,F);var body=command();body.put("reason","P4 isolated reverse after complete scope check");body.put("expectedBatches",ctx.get("expectedBatches"));body.put("expectedExecutions",ctx.get("expectedExecutions"));return body;}
    long origin(long batch){return jdbc.queryForObject("SELECT origin_operation_id FROM metal_production_batch WHERE id=?",Long.class,batch);}
    List<Map<String,Object>> physical(){return jdbc.queryForList("SELECT id,net_weight,quantity FROM metal_storage_stock WHERE factory_id=? ORDER BY id",F);}
    List<Map<String,Object>> ownership(){return jdbc.queryForList("SELECT * FROM metal_storage_ownership WHERE factory_id=? ORDER BY stock_id,owner_id",F);}
    long dashboardQuantity(int step){var result=new DashboardService(jdbc,scope(),mock(QuoteRuleService.class)).productionProgress(F,1,50);var order=StorageSupport.maps(result.get("rows")).stream().filter(o->String.valueOf(ORDER).equals(o.get("id"))).findFirst().orElseThrow();var product=StorageSupport.maps(order.get("products")).get(0);var row=StorageSupport.maps(product.get("steps")).stream().filter(s->String.valueOf(98010+step).equals(s.get("id"))).findFirst().orElseThrow();return Long.parseLong(row.get("completedQuantity").toString());}
    Map<String,Object> partialWipSplit(long parent,long execution){
        var source=materials().wipContext(F,execution).get(0);var a=new LinkedHashMap<String,Object>();a.put("sourceAllocationId",source.get("sourceAllocationId"));a.put("netWeight","700.00");a.put("quantity",70);a.put("allocationBasis","CONFIRMED_BALANCE");a.put("returnableWeight","20.00");a.put("returnableQuantity",2);var r=new LinkedHashMap<String,Object>();r.put("clientKey","70");r.put("kind","WIP");r.put("plannedQuantity",70);r.put("processorId","1");r.put("wipAllocations",List.of(a));var body=splitCommand(parent,"PARTIAL_COMPLETION_WITH_WIP",List.of(stockResult("30",30,stockPart(parent,"300.00",30)),r));body.put("sourceExecutionId",String.valueOf(execution));body.put("sourceExecutionVersion",jdbc.queryForObject("SELECT version FROM metal_production_execution WHERE id=?",Integer.class,execution));return transforms().split(body);
    }
    @Test @Order(40) void reversePlanRestoresSourceCancelsAllResultsAndKeepsImmutableHistory(){
        login();tx.executeWithoutResult(status->{long parent=id(createBatch(100).get("batchId"));var children=planSplit(parent);long op=origin(id(children.get(0).get("batchId")));var before=counts();var ctx=reversals().context(op,F);assertEquals(true,ctx.get("allowed"));assertEquals(before,counts());var body=reverseCommand(op);var result=reversals().reverse(op,body);assertEquals(JSON.parseObject(JSON.toJSONString(result,com.alibaba.fastjson2.JSONWriter.Feature.WriteMapNullValue)),reversals().reverse(op,body));assertEquals("ACTIVE",jdbc.queryForObject("SELECT lifecycle FROM metal_production_batch WHERE id=?",String.class,parent));for(var child:children)assertEquals("CANCELLED",jdbc.queryForObject("SELECT lifecycle FROM metal_production_batch WHERE id=?",String.class,id(child.get("batchId"))));assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM metal_production_batch_edge WHERE operation_id=?",Integer.class,op));assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM metal_production_execution_operation WHERE reversal_of=?",Integer.class,op));assertEquals(before.get("metal_storage_event"),counts().get("metal_storage_event"));body.put("reason","changed request");assertThrows(ServiceException.class,()->reversals().reverse(op,body));assertAllBalanced();status.setRollbackOnly();});
    }
    @Test @Order(41) void reversePartialMergeAndOriginalStockSplitRestoresExactPhysicalOwnerAndSource(){
        login();tx.executeWithoutResult(status->{var children=completeFirstThenSplit();long a=id(children.get(0).get("batchId")),b=id(children.get(1).get("batchId")),split=origin(a);var stocks=physical();var owners=ownership();var twenty=mergeSource(b,"200.00",20);twenty.put("plannedQuantityForMerge",20);var result=transforms().merge(mergeCommand("PARTIAL_MERGE",List.of(mergeSource(a,"300.00",30),twenty)));long merge=id(result.get("operationId"));assertEquals(false,reversals().context(split,F).get("allowed"));var before=counts();reversals().reverse(merge,reverseCommand(merge));assertEquals("ACTIVE",jdbc.queryForObject("SELECT lifecycle FROM metal_production_batch WHERE id=?",String.class,a));assertEquals("ACTIVE",jdbc.queryForObject("SELECT lifecycle FROM metal_production_batch WHERE id=?",String.class,b));assertEquals("300.00",materials().stockContext(F,a).get(0).get("netWeight"));assertEquals("700.00",materials().stockContext(F,b).get(0).get("netWeight"));assertEquals(true,reversals().context(split,F).get("allowed"));reversals().reverse(split,reverseCommand(split));assertEquals(stocks,physical());assertEquals(owners,ownership());assertEquals(before.get("metal_storage_event"),counts().get("metal_storage_event"));assertAllBalanced();status.setRollbackOnly();});
    }
    @Test @Order(42) void wipReverseRestoresOpenOriginalAndOriginal700ReturnableAuthority(){
        login();tx.executeWithoutResult(status->{long parent=id(createBatch(100).get("batchId")),e=start(parent,1),raw=rawStock();issue(parent,e,raw,slice(raw,0),"1000.00",100,0);output(parent,e,"300.00",30,1);var original=jdbc.queryForList("SELECT * FROM metal_production_execution_event WHERE execution_id=? ORDER BY id",e);assertEquals(30,dashboardQuantity(1));var split=partialWipSplit(parent,e);long op=id(split.get("operationId"));var children=StorageSupport.maps(split.get("results"));long carried=id(children.get(1).get("executionId"));assertEquals(30,dashboardQuantity(1));assertEquals("20.00",materials().wipContext(F,carried).get(0).get("returnableWeight"));reversals().reverse(op,reverseCommand(op));assertEquals("OPEN",jdbc.queryForObject("SELECT status FROM metal_production_execution WHERE id=?",String.class,e));assertEquals("CANCELLED",jdbc.queryForObject("SELECT status FROM metal_production_execution WHERE id=?",String.class,carried));assertEquals(new BigDecimal("0.00"),jdbc.queryForObject("SELECT carry_out_weight FROM metal_production_execution WHERE id=?",BigDecimal.class,e));assertEquals("700.00",materials().remaining(e).get("weight"));assertEquals("700.00",materials().wipContext(F,e).get(0).get("returnableWeight"));assertEquals("0.00",materials().remaining(carried).get("weight"));assertEquals(original,jdbc.queryForList("SELECT * FROM metal_production_execution_event WHERE execution_id=? ORDER BY id",e));assertEquals(30,dashboardQuantity(1));var totals=(Map<?,?>)executions().report(ORDER,F).get("orderTotals");assertEquals("700.00",totals.get("inProcessWeight"));assertEquals("0.00",totals.get("balanceDifferenceWeight"));output(parent,e,"700.00",70,1);close(e);assertEquals(100,dashboardQuantity(1));assertAllBalanced();status.setRollbackOnly();});
    }
    @Test @Order(43) void reverseRequiresCompleteCurrentVersionsAndRejectsForgedFieldsAndForeignFactory(){
        login();tx.executeWithoutResult(status->{long parent=id(createBatch(100).get("batchId"));var children=planSplit(parent);long op=origin(id(children.get(0).get("batchId")));var before=counts();var missing=reverseCommand(op);missing.put("expectedBatches",List.of());assertThrows(ServiceException.class,()->reversals().reverse(op,missing));var stale=reverseCommand(op);var list=StorageSupport.maps(stale.get("expectedBatches"));list.get(0).put("version",999);stale.put("expectedBatches",list);assertThrows(ServiceException.class,()->reversals().reverse(op,stale));var forged=reverseCommand(op);forged.put("lifecycle","ACTIVE");assertThrows(ServiceException.class,()->reversals().reverse(op,forged));var foreign=reverseCommand(op);foreign.put("factoryId","9999");assertThrows(ServiceException.class,()->reversals().reverse(op,foreign));assertEquals(before,counts());status.setRollbackOnly();});
    }
    @Test @Order(44) void dispatchBlocksReverseAndReversingWarehouseUseAllowsIdentityReverse(){
        login();tx.executeWithoutResult(status->{var children=completeFirstThenSplit();long a=id(children.get(0).get("batchId")),op=origin(a);var stock=materials().stockContext(F,a).get(0);var reserve=dispatchReservation(id(stock.get("stockId")),id(stock.get("stockSliceId")),"100.00",10);reserve.put("type","SEMI_OUT");var held=reservations().replace(reserve);assertEquals(false,reversals().context(op,F).get("allowed"));var out=document("SEMI_OUT",StorageSupport.maps(held.get("lines")));out.put("customerId",String.valueOf(CUSTOMER));out.put("sessionId",held.get("sessionId"));out.put("reservationVersion",held.get("version"));var posted=post(out);var dispatchTrace=traces().trace(a,F,"BOTH",100,null);assertTrue(StorageSupport.maps(dispatchTrace.get("storageEvents")).stream().anyMatch(x->"DISPATCH".equals(x.get("action"))));assertEquals(false,reversals().context(op,F).get("allowed"));var before=counts();assertThrows(ServiceException.class,()->reversals().reverse(op,reverseCommand(op)));assertEquals(before,counts());var reverse=command();reverse.put("version",posted.get("version"));reverse.put("reviewRound",posted.get("reviewRound"));reverse.put("reviewerId","1");reverse.put("reason","P4 undo downstream dispatch first");var draft=orders().action(id(posted.get("id")),"reverse",reverse);var review=command();review.put("version",draft.get("version"));review.put("reviewRound",draft.get("reviewRound"));review.put("lines",List.of());orders().action(id(draft.get("id")),"review",review);assertTrue(StorageSupport.maps(traces().trace(a,F,"BOTH",100,null).get("storageEvents")).stream().anyMatch(x->"REVERSAL".equals(x.get("action"))));assertEquals(true,reversals().context(op,F).get("allowed"));reversals().reverse(op,reverseCommand(op));assertAllBalanced();status.setRollbackOnly();});
    }
    @Test @Order(45) void supplementOnCarriedExecutionCannotBeHiddenByUnchangedCarrySource(){
        login();tx.executeWithoutResult(status->{long parent=id(createBatch(100).get("batchId")),e=start(parent,1),raw=rawStock();issue(parent,e,raw,slice(raw,0),"1000.00",100,0);output(parent,e,"300.00",30,1);var split=partialWipSplit(parent,e);var children=StorageSupport.maps(split.get("results"));long batch=id(children.get(1).get("batchId")),carry=id(children.get(1).get("executionId")),op=id(split.get("operationId")),more=rawStock();issue(batch,carry,more,slice(more,0),"100.00",10,0);assertEquals(false,reversals().context(op,F).get("allowed"));var before=counts();assertThrows(ServiceException.class,()->reversals().reverse(op,reverseCommand(op)));assertEquals(before,counts());assertAllBalanced();status.setRollbackOnly();});
    }
    @Test @Order(46) void reverseSubsequentPlanSplitFirstAndTraceEveryBranchWithPagination(){
        login();tx.executeWithoutResult(status->{long parent=id(createBatch(100).get("batchId"));var children=planSplit(parent);long a=id(children.get(0).get("batchId")),first=origin(a);var body=splitCommand(a,"PLAN_SPLIT",List.of(new LinkedHashMap<>(Map.of("clientKey","10","kind","PLAN","plannedQuantity",10)),new LinkedHashMap<>(Map.of("clientKey","20","kind","PLAN","plannedQuantity",20))));var second=transforms().split(body);assertEquals(false,reversals().context(first,F).get("allowed"));var edges=new HashSet<String>();String cursor=null;int pages=0;do{var page=traces().trace(parent,F,"DOWNSTREAM",1,cursor);for(var edge:StorageSupport.maps(page.get("edges")))assertTrue(edges.add(edge.get("id").toString()));cursor=(String)page.get("nextCursor");pages++;}while(cursor!=null&&pages<10);assertEquals(4,edges.size());reversals().reverse(id(second.get("operationId")),reverseCommand(id(second.get("operationId"))));assertEquals(true,reversals().context(first,F).get("allowed"));reversals().reverse(first,reverseCommand(first));var trace=traces().trace(parent,F,"BOTH",100,null);assertEquals(4,StorageSupport.maps(trace.get("edges")).size());assertTrue(StorageSupport.maps(trace.get("edges")).stream().allMatch(x->Boolean.TRUE.equals(x.get("reversed"))||"1".equals(String.valueOf(x.get("reversed")))));assertEquals("ACTIVE",jdbc.queryForObject("SELECT lifecycle FROM metal_production_batch WHERE id=?",String.class,parent));assertAllBalanced();status.setRollbackOnly();});
    }
    @Test @Order(47) void traceIncludesTrueWarehouseProductionAndDeliveryFactsWithoutWriting(){
        login();tx.executeWithoutResult(status->{var children=completeFirstThenSplit();long batch=id(children.get(0).get("batchId"));var before=counts();var trace=traces().trace(batch,F,"UPSTREAM",100,null);assertFalse(StorageSupport.maps(trace.get("productionEvents")).isEmpty());assertFalse(StorageSupport.maps(trace.get("storageEvents")).isEmpty());assertFalse(StorageSupport.maps(trace.get("documents")).isEmpty());assertFalse(StorageSupport.maps(trace.get("materialSources")).isEmpty());assertTrue(StorageSupport.maps(trace.get("stockSlices")).stream().anyMatch(s->s.get("batchNumber")!=null&&s.get("stockNumber")!=null));assertEquals(before,counts());assertThrows(ServiceException.class,()->traces().trace(batch,9999L,"BOTH",100,null));assertThrows(ServiceException.class,()->traces().trace(batch,F,"INVALID",100,null));assertEquals(before,counts());assertAllBalanced();status.setRollbackOnly();});
    }
    @Test @Order(48) void reverseFaultAfterSourceAndOwnerWritesRollsBackAllChanges(){
        login();tx.executeWithoutResult(status->{var children=completeFirstThenSplit();long op=origin(id(children.get(0).get("batchId")));var body=reverseCommand(op);var before=counts();var physical=physical();var owners=ownership();var sources=jdbc.queryForList("SELECT * FROM metal_production_material_source WHERE factory_id=? ORDER BY id",F);var fault=new JdbcTemplate(jdbc.getDataSource()){@Override public int update(String sql,Object...args){if(sql.startsWith("UPDATE metal_storage_batch_slice SET weight=weight+?"))throw new IllegalStateException("P4 injected reverse failure");return super.update(sql,args);}};var service=new ProductionBatchReverseService(fault,scope());var nested=new TransactionTemplate(tx.getTransactionManager());nested.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_NESTED);assertThrows(IllegalStateException.class,()->nested.execute(s->service.reverse(op,body)));assertEquals(before,counts());assertEquals(physical,physical());assertEquals(owners,ownership());assertEquals(sources,jdbc.queryForList("SELECT * FROM metal_production_material_source WHERE factory_id=? ORDER BY id",F));assertAllBalanced();status.setRollbackOnly();});
    }
    @Test @Order(49) void historicalTransformWithoutOriginalResponsibilitySnapshotIsReadOnly(){
        login();tx.executeWithoutResult(status->{long parent=id(createBatch(100).get("batchId"));var children=planSplit(parent);long op=origin(id(children.get(0).get("batchId")));jdbc.update("UPDATE metal_production_execution_operation SET result=JSON_REMOVE(result,'$.reversalSnapshot') WHERE id=?",op);var before=counts();assertEquals(false,reversals().context(op,F).get("allowed"));assertThrows(ServiceException.class,()->reversals().reverse(op,reverseCommand(op)));assertFalse(StorageSupport.maps(traces().trace(parent,F,"BOTH",100,null).get("edges")).isEmpty());assertEquals(before,counts());status.setRollbackOnly();});
    }
    @Test @Order(50) void confirmedLossAppearsOnceInDashboardTrendRankingAndFactoryTotals(){
        login();tx.executeWithoutResult(status->{long batch=id(createBatch(100).get("batchId")),e=start(batch,1),raw=rawStock();issue(batch,e,raw,slice(raw,0),"1000.00",100,0);output(batch,e,"980.00",98,1);close(e);var result=new DashboardService(jdbc,scope(),mock(QuoteRuleService.class)).dashboard(F);for(String key:List.of("trend","ranking","factories")){BigDecimal total=StorageSupport.maps(result.get(key)).stream().map(row->new BigDecimal(row.get("loss").toString())).reduce(BigDecimal.ZERO,BigDecimal::add);assertEquals(0,new BigDecimal("20.00").compareTo(total),key);}assertEquals(98,dashboardQuantity(1));assertEquals("0.00",materials().remaining(e).get("weight"));assertAllBalanced();status.setRollbackOnly();});
    }
    @Test @Order(51) void finalProductStockSplitCompletesChildrenWithoutRepeatingOutputOrClearingDebt(){
        login();tx.executeWithoutResult(status->{long parent=id(createBatch(100).get("batchId")),stock=rawStock();for(int step=1;step<=3;step++){long e=start(parent,step);issue(parent,e,stock,slice(stock,step==1?0:parent),"1000.00",100,step==1?0:CUSTOMER);stock=output(parent,e,"1000.00",100,step);close(e);}assertEquals(100,dashboardQuantity(3));var body=splitCommand(parent,"STOCK_SPLIT",List.of(stockResult("30",30,stockPart(parent,"300.00",30)),stockResult("70",70,stockPart(parent,"700.00",70))));var children=StorageSupport.maps(transforms().split(body).get("results"));for(var child:children){long batch=id(child.get("batchId"));var complete=command();complete.put("version",batchVersion(batch));complete.put("reason","P4 accepted inherited final-stage product");assertEquals("COMPLETED",batches().complete(batch,complete).get("lifecycle"));}assertEquals(100,dashboardQuantity(3));var finish=command();finish.put("version",jdbc.queryForObject("SELECT version FROM metal_production_order WHERE id=?",Integer.class,ORDER));assertEquals("COMPLETED",executions().complete(ORDER,finish).get("status"));assertEquals(100L,jdbc.queryForObject("SELECT SUM(ev.quantity) FROM metal_production_execution_event ev JOIN metal_production_execution e ON e.id=ev.execution_id WHERE e.order_step_id=98013 AND ev.event_type='OUTPUT' AND ev.reversed=0",Long.class));assertEquals(new BigDecimal("1000.00"),jdbc.queryForObject("SELECT SUM(remaining_weight) FROM metal_storage_debt WHERE work_order_id=?",BigDecimal.class,ORDER));assertAllBalanced();status.setRollbackOnly();});
    }
    @Test @Order(52) void oldExecutionCreateEditAndImplicitOutboundCannotBypassUnifiedBatch(){
        login();tx.executeWithoutResult(status->{long batch=id(createBatch(100).get("batchId")),e=start(batch,1);var before=counts();assertThrows(ServiceException.class,()->executions().create(ORDER,command()));var edit=command();edit.put("version",0);edit.put("plannedQuantity",100);edit.put("processorId","1");edit.put("reason","attempt legacy edit");assertThrows(ServiceException.class,()->executions().edit(e,edit));var implicit=command();implicit.put("type","PRODUCTION_OUT");implicit.put("executionMode","NEW");implicit.put("orderId",String.valueOf(ORDER));implicit.put("orderItemId",String.valueOf(ITEM));implicit.put("orderStepId","98011");implicit.put("processorId","1");assertThrows(ServiceException.class,()->executions().ensureExecutionForOutbound(F,implicit,List.of()));assertEquals(before,counts());assertAllBalanced();status.setRollbackOnly();});
    }
    @Test @Order(53) void missingReverseAndTracePermissionsCannotReadOrChangeFactoryFacts(){
        login();tx.executeWithoutResult(status->{long parent=id(createBatch(100).get("batchId"));var children=planSplit(parent);long op=origin(id(children.get(0).get("batchId")));var body=reverseCommand(op);var before=counts();var scope=scope();when(scope.isAdmin()).thenReturn(false);var user=new SysUser();user.setUserId(2L);user.setUserName("p4-denied");user.setFactoryId(F);var actor=new LoginUser(2L,1L,user,Set.of());SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(actor,null,actor.getAuthorities()));var reverse=new ProductionBatchReverseService(jdbc,scope);assertEquals(403,assertThrows(ServiceException.class,()->reverse.context(op,F)).getCode());assertEquals(403,assertThrows(ServiceException.class,()->reverse.reverse(op,body)).getCode());assertEquals(403,assertThrows(ServiceException.class,()->new ProductionBatchTraceService(jdbc,scope).trace(parent,F,"BOTH",100,null)).getCode());assertEquals(before,counts());status.setRollbackOnly();});
    }
    @Test @Order(54) void cachedCompletionCannotReplace98ActualAcceptedProductPieces(){
        login();tx.executeWithoutResult(status->{long batch=id(createBatch(100).get("batchId")),stock=rawStock(),last=0;for(int step=1;step<=3;step++){long e=start(batch,step);issue(batch,e,stock,slice(stock,step==1?0:batch),"1000.00",100,step==1?0:CUSTOMER);stock=output(batch,e,step==3?"980.00":"1000.00",step==3?98:100,step);close(e);last=e;}jdbc.update("UPDATE metal_production_execution SET output_weight=1000,output_quantity=100 WHERE id=?",last);var finish=command();finish.put("version",batchVersion(batch));finish.put("reason","P4 cached100 cannot replace actual98");assertThrows(ServiceException.class,()->batches().complete(batch,finish));assertEquals("ACTIVE",jdbc.queryForObject("SELECT lifecycle FROM metal_production_batch WHERE id=?",String.class,batch));var step=command();step.put("version",jdbc.queryForObject("SELECT version FROM metal_production_order WHERE id=?",Integer.class,ORDER));assertThrows(ServiceException.class,()->executions().completeStep(ORDER,98013,step));assertEquals(98,dashboardQuantity(3));assertAllBalanced();status.setRollbackOnly();});
    }
    @Test @Order(55) void deliveryBeforeInheritedBatchCompletionDoesNotEraseAcceptedProduction(){
        login();tx.executeWithoutResult(status->{long parent=id(createBatch(100).get("batchId")),stock=rawStock();for(int step=1;step<=3;step++){long e=start(parent,step);issue(parent,e,stock,slice(stock,step==1?0:parent),"1000.00",100,step==1?0:CUSTOMER);stock=output(parent,e,"1000.00",100,step);close(e);}var children=StorageSupport.maps(transforms().split(splitCommand(parent,"STOCK_SPLIT",List.of(stockResult("30",30,stockPart(parent,"300.00",30)),stockResult("70",70,stockPart(parent,"700.00",70))))).get("results"));long shipped=id(children.get(0).get("batchId"));var reserve=dispatchReservation(stock,slice(stock,shipped),"300.00",30);reserve.put("type","PRODUCT_OUT");var held=reservations().replace(reserve);var out=document("PRODUCT_OUT",StorageSupport.maps(held.get("lines")));out.put("customerId",String.valueOf(CUSTOMER));out.put("sessionId",held.get("sessionId"));out.put("reservationVersion",held.get("version"));post(out);assertEquals(0,jdbc.queryForObject("SELECT quantity FROM metal_storage_batch_slice WHERE batch_id=?",Integer.class,shipped));for(var child:children){long batch=id(child.get("batchId"));var complete=command();complete.put("version",batchVersion(batch));complete.put("reason","P4 production acceptance survives independent delivery");assertEquals("COMPLETED",batches().complete(batch,complete).get("lifecycle"));}assertEquals(100,dashboardQuantity(3));var finish=command();finish.put("version",jdbc.queryForObject("SELECT version FROM metal_production_order WHERE id=?",Integer.class,ORDER));assertEquals("COMPLETED",executions().complete(ORDER,finish).get("status"));assertEquals(70L,jdbc.queryForObject("SELECT SUM(quantity) FROM metal_storage_stock WHERE factory_id=? AND category='PRODUCT'",Long.class,F));assertEquals(new BigDecimal("1000.00"),jdbc.queryForObject("SELECT SUM(remaining_weight) FROM metal_storage_debt WHERE work_order_id=?",BigDecimal.class,ORDER));assertAllBalanced();status.setRollbackOnly();});
    }
    @Test @Order(56) void reverseOnlyActorCanRecoverOwnOperationWithoutExecutionPermission(){
        login();tx.executeWithoutResult(status->{long parent=id(createBatch(100).get("batchId"));var children=planSplit(parent);long op=origin(id(children.get(0).get("batchId")));var body=reverseCommand(op);jdbc.update("INSERT IGNORE INTO sys_user(user_id,dept_id,user_name,nick_name,password,status,del_flag,factory_id) VALUES(2,103,'p4-reverse-only','P4 reviewer','not_a_login_hash','0','0',9001)");var user=new SysUser();user.setUserId(2L);user.setUserName("p4-reverse-only");user.setFactoryId(F);var actor=new LoginUser(2L,1L,user,Set.of("metal:production-batch:reverse"));SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(actor,null,actor.getAuthorities()));var scope=scope();when(scope.isAdmin()).thenReturn(false);var result=new ProductionBatchReverseService(jdbc,scope).reverse(op,body);var recovered=new ProductionBatchService(jdbc,scope,new ProductionExecutionService(jdbc,scope)).operation(body.get("requestId").toString(),F);assertEquals(true,recovered.get("found"));assertEquals(result.get("operationId"),((Map<?,?>)recovered.get("result")).get("operationId"));assertAllBalanced();status.setRollbackOnly();});
    }
    @Test @Order(57) void undoDownstreamIssueThenCancelEmptyProcessingAllowsUpstreamTransformReverse(){
        login();tx.executeWithoutResult(status->{var children=completeFirstThenSplit();long batch=id(children.get(0).get("batchId")),original=origin(batch),e=start(batch,2);var stock=materials().stockContext(F,batch).get(0);var issued=issue(batch,e,id(stock.get("stockId")),id(stock.get("stockSliceId")),"300.00",30,CUSTOMER);assertEquals(false,reversals().context(original,F).get("allowed"));var reverse=command();reverse.put("version",issued.get("version"));reverse.put("reviewRound",issued.get("reviewRound"));reverse.put("reviewerId","1");reverse.put("reason","P4 reverse actual downstream issue before identity");var draft=orders().action(id(issued.get("id")),"reverse",reverse);var review=command();review.put("version",draft.get("version"));review.put("reviewRound",draft.get("reviewRound"));review.put("lines",List.of());orders().action(id(draft.get("id")),"review",review);var processing=((List<Map<String,Object>>)executions().flow(ORDER,F).get("executions")).stream().filter(row->id(row.get("id"))==e).findFirst().orElseThrow();assertEquals(true,processing.get("started"));assertEquals(true,processing.get("canCancel"));assertEquals(false,processing.get("canEdit"));var cancel=command();cancel.put("version",jdbc.queryForObject("SELECT version FROM metal_production_execution WHERE id=?",Integer.class,e));cancel.put("reason","已完全冲销，取消有效空加工记录，保留历史");executions().cancel(e,cancel);assertEquals("CANCELLED",jdbc.queryForObject("SELECT status FROM metal_production_execution WHERE id=?",String.class,e));assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM metal_production_execution_event WHERE execution_id=? AND reversed=1",Integer.class,e));assertEquals(true,reversals().context(original,F).get("allowed"));reversals().reverse(original,reverseCommand(original));assertAllBalanced();status.setRollbackOnly();});
    }
    @Test @Order(98) void concurrentSplitOfSameVersionCommitsExactlyOnce()throws Exception {
        login();long parent=tx.execute(s->id(createBatch(100).get("batchId")));var template=splitCommand(parent,"PLAN_SPLIT",List.of(new LinkedHashMap<>(Map.of("clientKey","30","kind","PLAN","plannedQuantity",30)),new LinkedHashMap<>(Map.of("clientKey","70","kind","PLAN","plannedQuantity",70))));var latch=new CountDownLatch(1);var executor=Executors.newFixedThreadPool(2);var futures=new ArrayList<Future<Boolean>>();
        try{for(int i=0;i<2;i++){var body=new LinkedHashMap<String,Object>(template);body.put("requestId",UUID.randomUUID().toString());futures.add(executor.submit(()->{login();try{assertTrue(latch.await(10,TimeUnit.SECONDS));return tx.execute(s->{try{transforms().split(body);return true;}catch(ServiceException ex){s.setRollbackOnly();return false;}});}finally{SecurityContextHolder.clearContext();}}));}latch.countDown();int committed=0;for(var f:futures)if(f.get(30,TimeUnit.SECONDS))committed++;assertEquals(1,committed);assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM metal_production_batch_edge WHERE source_batch_id=?",Integer.class,parent));assertEquals("SPLIT",jdbc.queryForObject("SELECT lifecycle FROM metal_production_batch WHERE id=?",String.class,parent));assertAllBalanced();}finally{executor.shutdownNow();}
    }

    @Test @Order(99) void concurrentReverseOfSameOperationCommitsOnlyOneCompensation()throws Exception {
        login();long source=jdbc.queryForObject("SELECT id FROM metal_production_batch WHERE factory_id=? AND lifecycle='ACTIVE' AND planned_quantity=30 ORDER BY id DESC LIMIT 1",Long.class,F);long operation=tx.execute(s->{var body=splitCommand(source,"PLAN_SPLIT",List.of(new LinkedHashMap<>(Map.of("clientKey","10","kind","PLAN","plannedQuantity",10)),new LinkedHashMap<>(Map.of("clientKey","20","kind","PLAN","plannedQuantity",20))));return id(transforms().split(body).get("operationId"));});var body=reverseCommand(operation);var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);var futures=new ArrayList<Future<Boolean>>();try{for(int i=0;i<2;i++){var command=new LinkedHashMap<String,Object>(body);command.put("requestId",UUID.randomUUID().toString());futures.add(pool.submit(()->{login();try{assertTrue(start.await(10,TimeUnit.SECONDS));return tx.execute(s->{try{reversals().reverse(operation,command);return true;}catch(ServiceException ex){s.setRollbackOnly();return false;}});}finally{SecurityContextHolder.clearContext();}}));}start.countDown();int commits=0;for(var result:futures)if(result.get(30,TimeUnit.SECONDS))commits++;assertEquals(1,commits);assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM metal_production_execution_operation WHERE factory_id=? AND reversal_of=?",Integer.class,F,operation));assertEquals("ACTIVE",jdbc.queryForObject("SELECT lifecycle FROM metal_production_batch WHERE id=?",String.class,source));assertAllBalanced();}finally{pool.shutdownNow();}
    }

    static void assertAllBalanced(){
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM metal_storage_stock s LEFT JOIN (SELECT factory_id,stock_id,SUM(weight) weight,SUM(quantity) quantity FROM metal_storage_batch_slice GROUP BY factory_id,stock_id) x ON x.factory_id=s.factory_id AND x.stock_id=s.id WHERE s.net_weight<>COALESCE(x.weight,0) OR s.quantity<>COALESCE(x.quantity,0)",Integer.class));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM metal_storage_batch_slice s LEFT JOIN (SELECT factory_id,stock_slice_id,SUM(weight) weight,SUM(quantity) quantity FROM metal_storage_batch_slice_owner GROUP BY factory_id,stock_slice_id) x ON x.factory_id=s.factory_id AND x.stock_slice_id=s.id WHERE s.weight<>COALESCE(x.weight,0) OR s.quantity<>COALESCE(x.quantity,0)",Integer.class));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM metal_storage_ownership o LEFT JOIN (SELECT s.factory_id,s.stock_id,o.owner_id,SUM(o.weight) weight,SUM(o.quantity) quantity FROM metal_storage_batch_slice_owner o JOIN metal_storage_batch_slice s ON s.id=o.stock_slice_id GROUP BY s.factory_id,s.stock_id,o.owner_id) x ON x.factory_id=o.factory_id AND x.stock_id=o.stock_id AND x.owner_id=o.owner_id WHERE o.weight<>COALESCE(x.weight,0) OR o.quantity<>COALESCE(x.quantity,0)",Integer.class));
    }
}










