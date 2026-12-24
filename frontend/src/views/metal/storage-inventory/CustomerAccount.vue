<template>
 <el-dialog v-model="visible" title="客户存欠与流水" width="min(1280px,96vw)" destroy-on-close>
  <el-form inline label-position="top" @submit.prevent>
   <el-form-item label="仓库"><el-select v-model="warehouse" aria-label="台账仓库" placeholder="请选择仓库">
    <el-option v-for="w in warehouses" :key="w.id" :value="w.id" :label="w.name"/>
   </el-select></el-form-item>
   <el-form-item label="客户"><el-select v-model="owner" aria-label="台账客户" clearable filterable placeholder="全部料权方">
    <el-option value="0" label="工厂自有"/><el-option v-for="c in customers" :key="c.id" :value="c.id" :label="c.name"/>
   </el-select></el-form-item>
   <el-form-item v-if="view==='summary'" label="汇总方式"><el-radio-group v-model="byMetal"><el-radio-button :value="true">按金属类型</el-radio-button><el-radio-button :value="false">按物料</el-radio-button></el-radio-group></el-form-item>
   <el-form-item v-if="view==='detail' && selectedMetal" :label="selectedMetal.groupStockId?'所选物料':'金属类型'"><el-tag closable @close="selectedMetal=null">{{selectedMetal.name}}</el-tag></el-form-item>
   <el-form-item label="物料"><el-select v-model="material" clearable filterable aria-label="台账物料" placeholder="全部物料"><el-option v-for="m in props.materials" :key="m.id" :value="String(m.id)" :label="[m.code,m.name].filter(Boolean).join(' / ')"/></el-select></el-form-item>
   <el-form-item v-if="view==='detail'" label="业务日期"><el-date-picker v-model="dates" type="daterange" value-format="YYYY-MM-DD" start-placeholder="开始日期" end-placeholder="结束日期"/></el-form-item>
  </el-form>
  <div class="actions">
   <template v-if="author">
    <el-button :disabled="!warehouse" @click="entry('IN','0')">录入工厂自有料</el-button>
    <el-button :disabled="!warehouse||!owner||owner==='0'" @click="entry('IN',owner)">录入客户寄存料</el-button>
    <el-button :disabled="!warehouse||!owner||owner==='0'" @click="entry('OUT',owner)">录入客户提料</el-button>
   </template>
   <el-button :disabled="!warehouse" @click="refresh">刷新</el-button>
   <el-button v-if="can('metal:inventory:export')" :disabled="!warehouse||loading||exporting||!!error" @click="exportRows">{{view==='summary'?'导出汇总':'导出明细'}}</el-button>
  </div>
  <el-tabs v-model="view"><el-tab-pane label="当前存欠汇总" name="summary"/><el-tab-pane v-if="can('metal:inventory:query')" label="逐笔进出明细" name="detail"/></el-tabs>
  <el-alert v-if="error" type="error" :title="error" :closable="false"/>
  <el-table v-loading="loading" :data="rows" border :empty-text="warehouse?'无匹配记录':'请选择仓库'">
   <el-table-column v-for="col in columns" :key="col[0]" :label="col[1]" :min-width="col[0]==='number'?175:120">
    <template #default="{row}"><el-button v-if="col[0]==='number'&&can('metal:warehouse-order:query')" link type="primary" @click="original(row)">{{row.number}}</el-button><span v-else>{{cell(row,col[0])||'—'}}</span></template>
   </el-table-column>
   <el-table-column v-if="view==='summary'&&can('metal:inventory:query')" label="操作"><template #default="{row}"><el-button link @click="showDetail(row)">查看流水</el-button></template></el-table-column>
  </el-table>
  <el-pagination v-model:current-page="page" :total="total" :page-size="16" layout="total, prev, pager, next"/>
 </el-dialog>
</template>
<script setup lang="ts">
import {computed,ref,watch,onBeforeUnmount} from 'vue'
import {useRouter} from 'vue-router'
import request from '@/utils/request'
import {message,useStorage,type Row} from '../storage-live/client'
import {typeNames} from '../storage-orders/model'
import {downloadCsv} from '../storage-preview/csv'
const props=defineProps<{warehouses:Row[];customers:Row[];materials:Row[]}>()
const emit=defineEmits<{entry:[kind:'IN'|'OUT',warehouse:string,owner:string]}>()
const {state,can,context}=useStorage(),router=useRouter()
const visible=ref(false),warehouse=ref(''),owner=ref(''),material=ref(''),view=ref<'summary'|'detail'>('summary'),dates=ref<string[]|null>(null)
const rows=ref<Row[]>([]),total=ref(0),page=ref(1),loading=ref(false),error=ref('')
const byMetal=ref(true),selectedMetal=ref<{id:string;name:string;groupStockId?:string}|null>(null)
function showDetail(row:Row){dates.value=null;owner.value=row.customerId;selectedMetal.value={id:row.metalTypeId,name:byMetal.value?row.metalType:[row.code,row.name].filter(Boolean).join(' / '),groupStockId:row.groupStockId};view.value='detail'}
const ledgerVersion=ref<string>(),exporting=ref(false)
function loadFirstPage(){if(page.value!==1)page.value=1;else void load()}
function refresh(){ledgerVersion.value=undefined;loadFirstPage()}
let epoch=0
const author=computed(()=>can('metal:warehouse-order:add')&&can('metal:warehouse-order:accept'))
const columns=computed(()=>{
 const common=[['warehouseName','仓库'],['customer','料权方'],['metalType','金属类型']]
 if(view.value==='detail'||!byMetal.value)common.push(['category','库存类别'],['code','编码'],['name','名称'])
 if(view.value==='detail')return [...common,['businessDate','业务日期'],['number','单据编号'],['type','单据类型'],['movement','变动类型'],['weight','变动重量（g）'],['pieces','变动件数'],['relatedNumber','关联冲销 / 原单']]
 return [...common,['held','在库存料（g）'],['pieces','在库件数'],...(can('metal:material-debt:list')?[['owed','工厂欠客户（g）'],['owedPieces','工厂欠客户（件）'],['due','客户欠工厂（g）'],['duePieces','客户欠工厂（件）']]:[])]
})
const params=computed(()=>({factoryId:state.factoryId,warehouseId:warehouse.value,byMetal:view.value==='summary'&&byMetal.value,metalTypeId:view.value==='detail'?selectedMetal.value?.id:undefined,groupStockId:view.value==='detail'?selectedMetal.value?.groupStockId:undefined,customerId:owner.value||undefined,materialId:material.value||undefined,start:view.value==='detail'?dates.value?.[0]:undefined,end:view.value==='detail'?dates.value?.[1]:undefined}))
function cell(row:Row,key:string){
 if(key==='type')return typeNames[row.type]||row.type
 if(key==='category')return ({RAW:'原材料',PRODUCT:'成品',SEMI:'半成品'} as Record<string,string>)[row.category]||row.category
 return String(row[key]??'')
}
function open(w:string,c:string){warehouse.value=w;owner.value=c;byMetal.value=true;selectedMetal.value=null;material.value='';dates.value=null;view.value='summary';visible.value=true}
function entry(kind:'IN'|'OUT',customer:string){emit('entry',kind,warehouse.value,customer)}
function original(row:Row){void router.push({path:'/metal/storage-orders',query:{detail:String(row.documentId),factoryId:state.factoryId}})}
async function load(){
 const ticket=++epoch,session=context();error.value='';rows.value=[];loading.value=false
 if(!visible.value||!warehouse.value){total.value=0;return}
 loading.value=true
 try{const r:any=await request({url:'/metal/storage-inventory/customer-account/'+view.value,params:{...params.value,pageNum:page.value,ledgerVersion:ledgerVersion.value},quiet:true})
  if(ticket!==epoch||session!==context())return
  ledgerVersion.value=r.data.ledgerVersion;rows.value=r.data.rows;total.value=r.data.total
  if(!rows.value.length&&page.value>1)page.value=1}
 catch(e){if(ticket===epoch){error.value=message(e);if(page.value===1)total.value=0}}finally{if(ticket===epoch)loading.value=false}
}
async function exportRows(){
 if(exporting.value)return
 exporting.value=true
 const ticket=epoch,session=context()
 try{
  const r:any=await request({url:'/metal/storage-inventory/customer-account/'+view.value+'/export',params:{...params.value,ledgerVersion:ledgerVersion.value},quiet:true})
  if(ticket!==epoch||session!==context())return
  const selectedCustomer=props.customers.find(c=>c.id===owner.value)
  const labels=[props.warehouses.find(w=>w.id===warehouse.value)?.name,owner.value==='0'?'工厂自有':selectedCustomer?.name||(owner.value?'客户'+owner.value:'全部客户'),view.value==='summary'?'当前存欠汇总':'逐笔进出明细',view.value==='summary'?(byMetal.value?'按金属类型':'按物料'):selectedMetal.value?.name,props.materials.find(m=>String(m.id)===material.value)?.name,params.value.start,params.value.end,new Date().toLocaleString('sv-SE').replaceAll(':','-')]
  const cols=columns.value
  downloadCsv(labels.filter(Boolean).join('_').replace(/[<>:"/\\|?*]/g,'-'),cols.map(c=>c[1]),r.data.map((row:Row)=>cols.map(c=>cell(row,c[0]))))
 }catch(e){if(ticket===epoch)error.value=message(e)}finally{exporting.value=false}
}
watch(warehouse,()=>{selectedMetal.value=null})
watch(view,current=>{if(current==='summary')selectedMetal.value=null})
watch([visible,view,params],([open,current],[wasOpen,previous])=>{
 if(open && wasOpen && previous==='summary' && current==='detail' && selectedMetal.value)loadFirstPage()
 else refresh()
})
watch(page,load)
watch(context,()=>{visible.value=false;epoch++})
onBeforeUnmount(()=>{epoch++})
defineExpose({open,load:refresh})
</script>
<style scoped>.actions{display:flex;flex-wrap:wrap;gap:8px;margin-bottom:12px}.el-select{width:200px}.el-pagination{margin-top:12px}</style>
