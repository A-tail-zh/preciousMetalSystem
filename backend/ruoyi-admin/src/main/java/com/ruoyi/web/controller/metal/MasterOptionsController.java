package com.ruoyi.web.controller.metal;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import com.ruoyi.common.core.controller.BaseController;
import com.ruoyi.common.core.domain.AjaxResult;
import com.ruoyi.metal.security.FactoryScope;
/**
 * 业务选项 HTTP 接口，负责请求映射、参数校验和接口权限声明，业务处理交给对应服务。
 */
@RestController @RequestMapping("/metal/options") public class MasterOptionsController extends BaseController {
 private final JdbcTemplate jdbc;private final FactoryScope scope;
 public MasterOptionsController(JdbcTemplate jdbc,FactoryScope scope){this.jdbc=jdbc;this.scope=scope;}
 /**
  * 获取当前用户可访问的工厂选项。
  */
 @GetMapping("/factories") @PreAuthorize("@ss.hasAnyPermi('metal:factory:list,metal:customer:list,metal:production-line:list,metal:metal-type:list,metal:product-type:list,metal:material-type:list,metal:process-type:list,metal:process-type:add,metal:process-type:remove,metal:product:list,metal:product:add,metal:product:edit,metal:material:list,metal:material:add,metal:material:edit,metal:process:list,metal:process:add,metal:process:edit,metal:quote-rule:list,metal:quote-rule:edit,metal:quotation:list,metal:customer:add,metal:customer:edit,metal:production-line:add,metal:production-line:edit,system:user:add,system:user:edit,system:role:add,system:role:edit,metal:warehouse-order:list,metal:warehouse-order:query,metal:warehouse-order:receive,metal:warehouse-order:accept,metal:storage-review:manage,metal:inventory:list,metal:inventory:query,metal:warehouse:list,metal:warehouse:query')")
 public AjaxResult factories(){Long id=scope.currentFactory();return success(id==null?jdbc.queryForList("SELECT CAST(factory_id AS CHAR) id,factory_name name FROM metal_factory WHERE del_flag='0' ORDER BY factory_id"):jdbc.queryForList("SELECT CAST(factory_id AS CHAR) id,factory_name name FROM metal_factory WHERE del_flag='0' AND factory_id=?",id));}
 /**
  * 获取本厂客户候选（仓储库存筛选、单据料权、借还料账等共用）。
  */
 @GetMapping("/customers")
 @PreAuthorize("@ss.hasAnyPermi('metal:inventory:list,metal:inventory:query,metal:inventory:add,metal:inventory:adjust,metal:warehouse-order:list,metal:warehouse-order:query,metal:warehouse-order:add,metal:warehouse-order:import,metal:material-debt:list,metal:customer:list')")
 public AjaxResult customers(@RequestParam Long factoryId) {
  Long factory = scope.resolveFactory(factoryId);
  return success(jdbc.queryForList(
    "SELECT CAST(customer_id AS CHAR) id,customer_name name,company_name companyName,version FROM metal_customer WHERE factory_id=? AND del_flag='0' ORDER BY company_name,customer_name,customer_id",
    factory));
 }
 /**
  * 获取可选择的产品资料。
  */
 @GetMapping("/products") @PreAuthorize("@ss.hasAnyPermi('metal:production-line:add,metal:production-line:edit')") public AjaxResult products(@RequestParam(required=false) Long factoryId){Long factory=scope.resolveFactory(factoryId);return success(jdbc.queryForList("SELECT CAST(product_id AS CHAR) id,product_name name FROM metal_product WHERE del_flag='0' AND factory_id=? ORDER BY product_id",factory));}
 @GetMapping("/lines") @PreAuthorize("@ss.hasPermi('metal:product:add')")
 public AjaxResult lines(@RequestParam Long factoryId) {
  return success(jdbc.queryForList("SELECT CAST(production_line_id AS CHAR) id,production_line_name name FROM metal_production_line WHERE factory_id=? ORDER BY production_line_id", scope.resolveFactory(factoryId)));
 }
 @GetMapping("/shortage-materials")
 @PreAuthorize("@ss.hasAnyPermi('metal:work-order:add,metal:work-order:edit')")
 public AjaxResult shortageMaterials(@RequestParam Long factoryId) {
  return success(jdbc.queryForList("SELECT CAST(material_id AS CHAR) id,material_code code,material_name name,measurement_mode measurementMode FROM metal_material WHERE factory_id=? AND del_flag='0' AND measurement_mode IN ('PIECE','WEIGHT') ORDER BY material_code,material_id",scope.resolveFactory(factoryId)));
 }
 @GetMapping("/production-owners")
 @PreAuthorize("@ss.hasAnyPermi('metal:work-order:add,metal:work-order:edit')")
 public AjaxResult productionOwners(@RequestParam Long factoryId) {
  return success(jdbc.queryForList("SELECT CAST(user_id AS CHAR) id,COALESCE(NULLIF(TRIM(nick_name),''),user_name) nickName FROM sys_user WHERE factory_id=? AND status='0' AND del_flag='0' ORDER BY user_id", scope.resolveFactory(factoryId)));
 }
 @GetMapping("/product-types") @PreAuthorize("@ss.hasAnyPermi('metal:product:list,metal:product:query,metal:product:add,metal:product:edit')")
 public AjaxResult productTypes(@RequestParam(required=false) Long factoryId){scope.resolveFactory(factoryId);return success(com.ruoyi.metal.service.ProductTypes.ALL.stream().map(name->Map.of("id",name,"name",name)).toList());}
 @GetMapping("/material-types") @PreAuthorize("@ss.hasAnyPermi('metal:material:list,metal:material:query,metal:material:add,metal:material:edit')")
 public AjaxResult materialTypes(@RequestParam(required=false) Long factoryId){Long factory=scope.resolveFactory(factoryId);return success(jdbc.queryForList("SELECT CAST(id AS CHAR) id,name,material_category materialCategory FROM metal_material_type WHERE factory_id=? ORDER BY name,id",factory));}
 /**
  * 获取可选择的工序资料或产品工序计划。
  */
 @GetMapping("/processes") @PreAuthorize("@ss.hasAnyPermi('metal:product:add,metal:product:edit')") public AjaxResult processes(@RequestParam(required=false) Long factoryId){Long factory=scope.resolveFactory(factoryId);return success(jdbc.queryForList("SELECT CAST(p.process_id AS CHAR) id,p.process_name name,CAST(p.process_type AS CHAR) processType,t.type_name processTypeName,p.semantic_code semanticCode FROM metal_process p LEFT JOIN metal_process_type t ON t.type_id=p.process_type AND t.factory_id=p.factory_id WHERE p.del_flag='0' AND p.factory_id=? ORDER BY p.process_id",factory));}
 /**
  * 获取指定工厂的有效角色选项。
  */
 @GetMapping("/roles") @PreAuthorize("@ss.hasAnyPermi('system:user:add,system:user:edit')")
 public AjaxResult roles(@RequestParam Long factoryId) {
  scope.check(factoryId);
  Set<String> owned = com.ruoyi.common.utils.SecurityUtils.getLoginUser().getPermissions();
  var params = new org.springframework.jdbc.core.namedparam.MapSqlParameterSource("factory", factoryId);
  String invalidMenu = "m.menu_id IS NULL OR m.status<>'0'";
  if (!scope.isAdmin() && !owned.contains("*:*:*")) {
   invalidMenu += " OR (COALESCE(TRIM(m.perms),'')<>'' AND m.perms NOT IN (:owned))";
   params.addValue("owned", owned.isEmpty() ? List.of("") : owned);
  }
  String sql = "SELECT CAST(r.role_id AS CHAR) id,r.role_name name FROM sys_role r "
      + "WHERE r.factory_id=:factory AND r.del_flag='0' AND r.status='0' AND r.role_id<>1 "
      + "AND NOT EXISTS (SELECT 1 FROM sys_role_menu rm LEFT JOIN sys_menu m ON m.menu_id=rm.menu_id "
      + "WHERE rm.role_id=r.role_id AND (" + invalidMenu + ")) ORDER BY r.role_sort,r.role_id";
  return success(new org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate(jdbc).queryForList(sql, params));
 }
 /**
  * 获取当前用户可以授予的菜单和按钮权限选项。
  */
 @GetMapping("/menus") @PreAuthorize("@ss.hasAnyPermi('system:role:add,system:role:edit')") public AjaxResult menus(){Set<String> owned=com.ruoyi.common.utils.SecurityUtils.getLoginUser().getPermissions();List<Map<String,Object>> all=jdbc.queryForList("SELECT CAST(menu_id AS CHAR) id,CAST(parent_id AS CHAR) parentId,menu_name name,perms,component,menu_type menuType FROM sys_menu WHERE status='0' ORDER BY order_num,menu_id");return success(com.ruoyi.metal.security.BusinessMenuOptions.filter(all,scope.isAdmin(),owned));}
}
