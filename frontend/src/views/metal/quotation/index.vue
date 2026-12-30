<template>
<section class="quote-page">
 <el-form :model="{factoryId}" label-width="160px" label-position="left" :disabled="calculating"><el-form-item class="quote-factory" label="所属工厂" prop="factoryId" :rules="[requiredRule('所属工厂',true,true)]"><el-select v-if="permission.isAdmin.value" v-model="factoryId" :disabled="calculating||!!pendingPayload" aria-label="所属工厂" placeholder="请选择所属工厂" filterable><el-option v-for="factory in factories" :key="factory.id" :label="factory.name" :value="factory.id"/></el-select><el-input v-else :model-value="factories.find(f=>f.id===factoryId)?.name??''" aria-label="所属工厂" readonly/></el-form-item></el-form>
 <el-form ref="quoteForm" :model="{items,factoryId,productionCycle,metalPriceValidity}" label-width="160px" label-position="left" scroll-to-error :disabled="calculating||!canSave">
 <el-form-item class="quote-factory" label="所需加工周期" prop="productionCycle" :rules="[requiredRule('所需加工周期')]"><el-input v-model="productionCycle" aria-label="所需加工周期" maxlength="100" placeholder="例如：30个工作日"/></el-form-item>
 <el-form-item class="quote-factory" label="金属报价时效" prop="metalPriceValidity" :rules="[requiredRule('金属报价时效')]"><el-input v-model="metalPriceValidity" aria-label="金属报价时效" maxlength="100" placeholder="例如：24小时"/></el-form-item>
 <div v-for="(item,index) in items" :key="item.key" class="goods-item">
  <el-form-item label="已有产品"><el-select v-model="item.productId" clearable filterable placeholder="可选择已有产品带入规格和净重" @visible-change="visible=>{if(visible)void load()}" @change="selectProduct(item)"><el-option v-for="p in catalogProducts" :key="p.id" :label="p.name" :value="p.id"/></el-select></el-form-item>
  <el-form-item label="加工类型" :prop="`items.${index}.processingType`" :rules="[requiredRule('加工类型',true,true)]"><el-select aria-label="加工类型" v-model="item.processingType" placeholder="请选择加工类型" @change="processingChanged(item)"><el-option v-for="type in processingTypes" :key="type.value" :value="type.value" :label="type.label"/></el-select></el-form-item>
  <el-form-item label="金属类型" :prop="`items.${index}.metalTypeId`" :rules="[requiredRule('金属类型',true,true)]"><el-select aria-label="金属类型" v-model="item.metalTypeId" filterable @change="applyPrices(item);geometryChanged(item)" placeholder="请选择金属类型"><el-option v-for="metal in metals" :key="metal.id" :value="metal.id" :label="metal.name"/></el-select></el-form-item>
  <el-form-item label="产品类型" :prop="`items.${index}.productType`" :rules="[requiredRule('产品类型',true,true)]" :error="item.productType&&!productTypes.includes(item.productType)?'所选类型已失效，请重新选择':''"><el-select aria-label="产品类型" v-model="item.productType" :disabled="!factoryId||loadError" :placeholder="factoryId?'请选择产品类型':'请先选择所属工厂'" @visible-change="visible=>{if(visible)void load()}" @change="categoryChanged(item)"><el-option v-for="type in productTypes" :key="type" :value="type"/></el-select></el-form-item>
  <el-form-item label="商品数量" :prop="`items.${index}.quantity`" :rules="integerRules('商品数量')"><el-input aria-label="商品数量" v-model="item.quantity" inputmode="numeric"/></el-form-item>
  <el-form-item label="计费类别" :prop="`items.${index}.feeUnit`" :rules="[requiredRule('计费类别',true,true)]"><el-radio-group v-model="item.feeUnit" @change="applyPrices(item,false)"><el-radio-button value="WEIGHT">按克</el-radio-button><el-radio-button value="PIECE">按件</el-radio-button></el-radio-group></el-form-item>
  <el-form-item v-for="field in weightFields(item)" :key="field.key" :label="field.label" :prop="`items.${index}.${field.key}`" :rules="[fieldRule(v=>decimalError(v,field.label,field.key==='lossRate'?{max:100}:{positive:field.key==='advanceWeight'}))]"><el-input v-if="field.key==='lossRate'" :aria-label="field.label" v-model="item.lossRate" inputmode="decimal"/><BusinessDecimalInput v-else :aria-label="field.label" v-model="item[field.key]" inputmode="decimal"/></el-form-item>
  <el-form-item v-for="d in dimensions(item)" :key="d.key" :label="d.label+'（'+(d.unit??'cm')+'）'" :prop="`items.${index}.dimensions.${d.key}`" :rules="d.key==='angle' && !item.dimensions[d.key]?[]:[fieldRule(v=>decimalError(v,d.label,{positive:!d.allowZero}))]"><el-input v-if="derivedDimension(d.key)" :model-value="item.dimensions[d.key]" readonly/><BusinessDecimalInput v-else :preserve-precision="item.productType==='环形靶材/环'" :model-value="item.dimensions[d.key]" :aria-label="d.label+'（'+(d.unit??'cm')+'）'" @update:model-value="value=>{item.dimensions[d.key]=value;geometryChanged(item)}" inputmode="decimal"/></el-form-item>
  <el-form-item label="单件理论净重（g）" :prop="`items.${index}.weight`" :rules="[fieldRule(v=>v?decimalError(v,'单件理论净重',{positive:true}):'')]"><BusinessDecimalInput :model-value="item.weight || item.calculatedWeight" aria-label="单件理论净重（g）" placeholder="自动计算或输入核定净重" @update:model-value="value=>{item.weight=value;if(!value)void previewWeight(item)}"/></el-form-item>
  <p v-if="item.reviewAmount" class="notice" role="status">请核对更新后的单件净重 {{item.calculatedWeight}} g，商品金额 {{item.reviewAmount}} 元，再点击开始计算。</p>
  <el-button v-if="items.length>1" class="remove-goods" link type="danger" aria-label="移除商品" title="移除商品" @click="items.splice(index,1)"><span aria-hidden="true">×</span></el-button>
 </div>
 <div class="calculate-row"><el-button type="primary" @click="items.push(blank())">添加商品</el-button><el-button type="primary" :loading="calculating" :disabled="loading||loadError||!contextLoaded||(!pendingPayload&&invalidTypes)||factoryLoading||!factoryId||!canSave" @click="calculate(false)">开始计算</el-button></div>
 </el-form>
 <p v-if="loadError" role="alert"><span>{{saved?'规则刷新失败，当前规则状态未知；保留上次已保存报价，正在自动重试。':'金属及规则加载失败，正在自动重试。'}}</span> <el-button link type="primary" :disabled="loading" @click="load">重试</el-button></p>
 <p v-if="factoryError" role="alert">工厂加载失败，正在自动重试。</p>
 <QuotationDetail v-if="saved" :quote="saved" class="quote-results" @download="downloadQuote"/>
 <section class="history"><h3>历史报价</h3><div class="history-query"><el-input :disabled="!factoryId" v-model="query.quoteNo" aria-label="历史报价单号" placeholder="报价单号" maxlength="32"/><el-button class="list-action list-action--primary" :disabled="historyLoading||!factoryId" @click="query.pageNum=1;loadHistoryList()">查询</el-button></div>
  <el-table v-loading="historyLoading" :data="historyRows" border><el-table-column prop="quoteNo" label="报价单号" min-width="190"/><el-table-column prop="factoryName" label="所属工厂" min-width="140"/><el-table-column prop="categories" label="商品类别" min-width="160"/><el-table-column prop="totalPrice" label="金额（元）" min-width="140" :formatter="decimalColumn"/><el-table-column prop="createTime" label="保存时间" min-width="170"/><el-table-column label="操作" min-width="140"><template #default="{row}"><el-button class="list-action list-action--primary list-action--row" link type="primary" @click="viewHistory(row.id)">查看</el-button><el-button class="list-action list-action--download list-action--row" link type="primary" @click="downloadQuote(row)">下载</el-button></template></el-table-column></el-table>
  <p v-if="historyError" role="alert">历史报价加载失败 <el-button link @click="loadHistoryList">重试</el-button></p>
  <el-pagination :disabled="!factoryId||historyLoading" v-model:current-page="query.pageNum" v-model:page-size="query.pageSize" :page-sizes="[16,32,64]" :total="historyTotal" layout="total, sizes, prev, pager, next" @size-change="query.pageNum=1;loadHistoryList()" @current-change="loadHistoryList"/>
 </section>
 <el-dialog v-model="historyVisible" title="历史报价详情" width="min(1200px,96vw)" destroy-on-close @closed="history=undefined;detailEpoch++"><QuotationDetail v-if="history" :quote="history" @download="downloadQuote"/></el-dialog>
</section>
</template>
<script setup lang="ts">
import BusinessDecimalInput from '@/components/BusinessDecimalInput.vue'
import QuotationDetail from './QuotationDetail.vue'
import {ref,reactive,computed,watch,onMounted,onBeforeUnmount} from 'vue'
import type {FormInstance} from 'element-plus'
import {ElMessage} from 'element-plus'
import request from '@/utils/request'
import {requiredRule,integerRules,fieldRule,decimalError,applyFieldErrors} from '@/utils/input-validation'
import {productFields,productTypes,productDimensionValues,derivedDimension,updateDerivedDimensions} from '../master-config'
import {decimalColumn,roundDecimal} from '@/utils/business-decimal'
import {useActionPermission} from '@/composables/useActionPermission'
import useUserStore from '@/store/modules/user'
import {getToken} from '@/utils/auth'
import {createUUID} from '@/utils/uuid'
const user=useUserStore(),permission=useActionPermission(),canSave=computed(()=>permission.has('metal:quotation:add'))
const identity=()=>JSON.stringify([user.sessionReady,user.token,String(user.id),[...user.permissions].sort()])
const sessionCurrent=()=>!disposed&&user.sessionReady&&!!user.token&&user.token===getToken()
let key=0,epoch=0,loadEpoch=0,listEpoch=0,detailEpoch=0,sessionEpoch=0,disposed=false,ruleSnapshot='',retryPending=false
let refreshTimer:ReturnType<typeof setInterval>|undefined,pendingPayload:Record<string,any>|undefined
const processingTypes=[{value:'MATERIAL_CUSTOM',label:'来料定制'},{value:'DIRECT_CUSTOM',label:'直接定制'},{value:'SHORTAGE_CUSTOM',label:'欠料定制'}]
const blank=()=>({key:++key,processingType:'',metalTypeId:'',productType:'',quantity:'',feeUnit:'WEIGHT',processingPrice:'',advanceWeight:'',metalPrice:'',lossRate:'',weight:'',calculatedWeight:'',reviewAmount:'',productId:'',geometryRevision:0,dimensions:{} as Record<string,string>})
const items=ref([blank()]),metals=ref<{id:string;name:string}[]>([]),factories=ref<{id:string;name:string}[]>([]),factoryId=ref(''),productionCycle=ref('30个工作日'),metalPriceValidity=ref('24小时'),quoteForm=ref<FormInstance>(),loading=ref(false),loadError=ref(false),factoryLoading=ref(false),calculating=ref(false),saved=ref<Record<string,any>>()
const historyRows=ref<Record<string,any>[]>([]),historyTotal=ref(0),historyLoading=ref(false),historyError=ref(false),history=ref<Record<string,any>>(),historyVisible=ref(false)
const query=reactive({quoteNo:'',pageNum:1,pageSize:16})
const factoryError=ref(false),contextLoaded=ref(false)
const invalidTypes=computed(()=>items.value.some(item=>!!item.productType&&!productTypes.includes(item.productType)))
function weightFields(item:ReturnType<typeof blank>){
 const fields=[{key:'lossRate',label:'理论损耗率（%）'},{key:'processingPrice',label:'加工单价（元/'+(item.feeUnit==='PIECE'?'件':'g')+'）'}] as {key:'lossRate'|'processingPrice'|'advanceWeight'|'metalPrice';label:string}[]
 if(item.processingType==='SHORTAGE_CUSTOM')fields.push({key:'advanceWeight',label:'预计欠料重量（g）'})
 if(item.processingType==='DIRECT_CUSTOM')fields.push({key:'metalPrice',label:'金属单价（元/g）'})
 return item.processingType?fields:[]
}
type PriceRule={metalTypeId:string;materialPrice?:string;shortagePrice?:string;metalPrice?:string;materialFeeUnit?:string;shortageFeeUnit?:string}
const priceRules=ref<PriceRule[]>([])
function applyPrices(item:ReturnType<typeof blank>,updateMetal=true){
 const rule=priceRules.value.find(r=>r.metalTypeId===item.metalTypeId)
 const shortage=item.processingType==='SHORTAGE_CUSTOM'
 const unit=shortage?rule?.shortageFeeUnit:rule?.materialFeeUnit
 item.processingPrice=item.processingType && unit===item.feeUnit ? (shortage?rule?.shortagePrice:rule?.materialPrice)??'' : ''
 if(updateMetal)item.metalPrice=item.processingType==='DIRECT_CUSTOM'?rule?.metalPrice??'':''
}
function processingChanged(item:ReturnType<typeof blank>){item.advanceWeight='';applyPrices(item)}
function dimensions(item:{productType:string}){return productFields(item)}
const catalogProducts=ref<{id:string;name:string;metalTypeId:string;productType:string;dimensions:Record<string,string>;weight:string|null}[]>([])
function selectProduct(item:ReturnType<typeof blank>){
 const product=catalogProducts.value.find(p=>p.id===item.productId)
 if(!product)return
 Object.assign(item,{metalTypeId:product.metalTypeId,productType:product.productType,dimensions:productDimensionValues(product),weight:product.weight||'',calculatedWeight:'',geometryRevision:item.geometryRevision+1})
 applyPrices(item)
 if(!item.weight)void previewWeight(item)
}
function categoryChanged(item:ReturnType<typeof blank>){item.dimensions={};item.dimensions=Object.fromEntries(dimensions(item).map(d=>[d.key,'']));geometryChanged(item)}
function geometryChanged(item:ReturnType<typeof blank>){
 updateDerivedDimensions(item.dimensions,item.productType)
 item.weight='';item.calculatedWeight='';item.productId=''
 void previewWeight(item)
}
async function previewWeight(item:ReturnType<typeof blank>){
 const revision=++item.geometryRevision,factory=factoryId.value
 if(!item.metalTypeId||!item.productType||dimensions(item).some(d=>d.key!=='angle'&&decimalError(item.dimensions[d.key],d.label,{positive:true})))return
 const current=()=>sessionCurrent()&&factory===factoryId.value&&revision===item.geometryRevision&&items.value.includes(item)
 try{
  const pricing=item.reviewAmount?{processingType:item.processingType,feeUnit:item.feeUnit,...Object.fromEntries(weightFields(item).map(field=>[field.key,item[field.key]]))}:{}
  const r:any=await request({url:'/metal/quotation/calculate',method:'post',params:{factoryId:factory},headers:{repeatSubmit:false},isContextCurrent:current, data:{metalTypeId:item.metalTypeId,productType:item.productType,dimensions:{...item.dimensions},quantity:item.reviewAmount?Number(item.quantity):1,...pricing}})
  if(current()&&!item.weight){item.calculatedWeight=r.data.unitWeight||'';if(item.reviewAmount)item.reviewAmount=r.data.totalPrice}
 }catch{/* 请求组件向用户展示当前请求的错误。 */}
}
function invalidate(){epoch++;saved.value=undefined;pendingPayload=undefined;retryPending=false;for(const item of items.value)item.reviewAmount=''}
watch(()=>[factoryId.value,productionCycle.value,metalPriceValidity.value,...items.value.map(({calculatedWeight,geometryRevision,reviewAmount,...input})=>JSON.stringify(input))].join('|'),invalidate,{flush:'sync'})
async function load(){
 if(loading.value||!sessionCurrent()||!factoryId.value)return
 const round=++loadEpoch,session=sessionEpoch,account=identity(),factory=factoryId.value,current=()=>sessionCurrent()&&account===identity()&&factory===factoryId.value&&round===loadEpoch&&session===sessionEpoch;loading.value=true
 try{
  const r:any=await request({url:'/metal/quotation/context',params:{factoryId:factory},isContextCurrent:current});if(!current())return
  const snapshot=JSON.stringify([r.data.metalTypes,r.data.rules,r.data.volumeRule])
  if(ruleSnapshot&&snapshot!==ruleSnapshot)await Promise.all(items.value.filter(item=>!item.weight).map(previewWeight))
  if(!current())return
  ruleSnapshot=snapshot;priceRules.value=r.data.rules;metals.value=r.data.metalTypes;catalogProducts.value=(r.data.products||[]).filter((p:{productType:string})=>productTypes.includes(p.productType));contextLoaded.value=true;loadError.value=false
 }catch{if(current())loadError.value=true}finally{if(current())loading.value=false}
 if(current()&&!loadError.value&&!calculating.value&&retryPending)void calculate(true)
}
function refreshRules(){if(document.visibilityState!=='hidden'&&permission.has('metal:quotation:list')){void load();if(factoryError.value)void loadFactories()}}
async function loadFactories(){if(factoryLoading.value||!sessionCurrent())return;const session=sessionEpoch,account=identity(),current=()=>sessionCurrent()&&account===identity()&&session===sessionEpoch;factoryLoading.value=true;try{const r:any=await request({url:'/metal/quotation/factories',isContextCurrent:current});if(current()){factoryError.value=false;factories.value=r.data;if(!permission.isAdmin.value&&!factoryId.value&&r.data.length===1)factoryId.value=r.data[0].id}}catch{if(current())factoryError.value=true}finally{if(current())factoryLoading.value=false}}
async function calculate(automatic=false){
 if(!sessionCurrent()||calculating.value||loading.value||loadError.value||!canSave.value||!factoryId.value||!contextLoaded.value||(!pendingPayload&&invalidTypes.value)||automatic&&!pendingPayload)return
 const session=sessionEpoch,draft=epoch,account=identity()
 if(!await quoteForm.value?.validate().catch(()=>false)||!sessionCurrent()||account!==identity()||session!==sessionEpoch||draft!==epoch)return
 const current=()=>sessionCurrent()&&account===identity()&&session===sessionEpoch&&draft===epoch&&canSave.value
 if(calculating.value)return
 if(!pendingPayload)pendingPayload={requestId:createUUID(),factoryId:factoryId.value,productionCycle:productionCycle.value.trim(),metalPriceValidity:metalPriceValidity.value.trim(),items:items.value.map(item=>({processingType:item.processingType,feeUnit:item.feeUnit,...(item.weight?{weight:roundDecimal(item.weight)}:{expectedUnitWeight:item.calculatedWeight||undefined}),...Object.fromEntries(weightFields(item).map(field=>[field.key,field.key==='lossRate'?item.lossRate:roundDecimal(item[field.key])])),metalTypeId:item.metalTypeId,productType:item.productType,quantity:Number(item.quantity),dimensions:item.productType==='环形靶材/环'?{...item.dimensions}:Object.fromEntries(Object.entries(item.dimensions).map(([k,v])=>[k,roundDecimal(v)]))}))}
 const payload=pendingPayload;retryPending=false;calculating.value=true;saved.value=undefined
 try{
  const r:any=await request({url:'/metal/quotation/save',method:'post',headers:{repeatSubmit:false},isContextCurrent:current,data:payload})
  if(!current())return
  saved.value=r.data;pendingPayload=undefined;for(const item of items.value)item.reviewAmount='';void loadHistoryList()
 }catch(error:any){
  if(current()){
   retryPending=!!error?.isAxiosError&&(!error.response||error.response.status>=500)
   if(!retryPending)pendingPayload=undefined
   for(const change of error?.weightChanges??[]){
    const item=items.value[change.index]
    if(item){item.geometryRevision++;item.calculatedWeight=change.unitWeight;item.reviewAmount=change.totalPrice}
   }
   applyFieldErrors(quoteForm.value,error)
  }
 }finally{if(current())calculating.value=false}
}
async function loadHistoryList(){
 if(!permission.has('metal:quotation:list')||!factoryId.value)return
 const factory=factoryId.value,round=++listEpoch,session=sessionEpoch,account=identity(),current=()=>sessionCurrent()&&account===identity()&&round===listEpoch&&session===sessionEpoch&&factory===factoryId.value;historyLoading.value=true
 try{const r:any=await request({url:'/metal/quotation/orders',params:{...query,factoryId:factory},isContextCurrent:current});if(current()){historyRows.value=r.rows;historyTotal.value=r.total;historyError.value=false}}catch{if(current())historyError.value=true}finally{if(current())historyLoading.value=false}
}
async function viewHistory(id:string){if(!factoryId.value)return;const factory=factoryId.value,round=++detailEpoch,session=sessionEpoch,account=identity(),current=()=>sessionCurrent()&&account===identity()&&round===detailEpoch&&session===sessionEpoch&&factory===factoryId.value;history.value=undefined;try{const r:any=await request({url:'/metal/quotation/orders/'+id,params:{factoryId:factory},isContextCurrent:current});if(current()){history.value=r.data;historyVisible.value=true}}catch{}}
async function downloadQuote(quote:Record<string,any>){if(!factoryId.value||String(quote.factoryId)!==factoryId.value)return;const factory=factoryId.value,round=listEpoch,session=sessionEpoch,account=identity(),current=()=>sessionCurrent()&&account===identity()&&session===sessionEpoch&&factory===factoryId.value&&round===listEpoch;try{const blob:Blob=await request({url:'/metal/quotation/orders/'+quote.id+'/download',params:{factoryId:factory},responseType:'blob',isContextCurrent:current});if(!current())return;if(blob.type.includes('json')){ElMessage.error('报价单下载失败，请重试');return}const url=URL.createObjectURL(blob),a=document.createElement('a');a.href=url;a.download=quote.quoteNo+'.doc';a.click();URL.revokeObjectURL(url)}catch{}}
permission.onChange(()=>{sessionEpoch++;invalidate();loadEpoch++;listEpoch++;detailEpoch++;ruleSnapshot='';loading.value=false;loadError.value=false;factoryLoading.value=false;factoryError.value=false;calculating.value=false;history.value=undefined;historyVisible.value=false;historyRows.value=[];historyTotal.value=0;metals.value=[];catalogProducts.value=[];priceRules.value=[];contextLoaded.value=false;factories.value=[];factoryId.value='';productionCycle.value='30个工作日';metalPriceValidity.value='24小时';items.value=[blank()];if(permission.has('metal:quotation:list'))start()})
function start(){void loadFactories().then(load).catch(()=>{})}
watch(factoryId,()=>{listEpoch++;detailEpoch++;query.quoteNo='';query.pageNum=1;historyRows.value=[];historyTotal.value=0;historyLoading.value=false;historyError.value=false;historyVisible.value=false;history.value=undefined;++loadEpoch;loading.value=false;ruleSnapshot='';metals.value=[];catalogProducts.value=[];priceRules.value=[];contextLoaded.value=false;loadError.value=false;for(const item of items.value){item.metalTypeId='';item.productType='';item.dimensions={};item.weight='';item.calculatedWeight='';item.productId='';item.processingPrice='';item.metalPrice='';item.geometryRevision++}void load();void loadHistoryList()},{flush:'sync'})
onMounted(()=>{start();refreshTimer=setInterval(refreshRules,15000);window.addEventListener('focus',refreshRules);document.addEventListener('visibilitychange',refreshRules)})
onBeforeUnmount(()=>{disposed=true;sessionEpoch++;invalidate();loadEpoch++;listEpoch++;detailEpoch++;clearInterval(refreshTimer);window.removeEventListener('focus',refreshRules);document.removeEventListener('visibilitychange',refreshRules)})
</script>
<style scoped>
.quote-page{padding:16px;background:var(--business-canvas);box-sizing:border-box;min-height:calc(var(--design-height,100vh) - 56px)}.goods-item{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));align-items:start;gap:0 24px;background:#fff;padding:24px;margin-top:16px;border:1px solid var(--business-border);border-radius:8px;max-width:1100px}.goods-item :deep(.el-input),.goods-item :deep(.el-select){width:100%}.goods-item .el-form-item{min-width:0}.notice{grid-column:1/-1;color:#909399}.calculate-row{display:flex;gap:12px;margin-top:16px;flex-wrap:wrap}.result-table{margin-top:24px}.history{margin-top:32px}.history-query{display:flex;gap:12px;flex-wrap:wrap;margin-bottom:16px}.history-query .el-input,.history-query .el-select{width:240px;max-width:100%}.quote-results{margin-top:24px}.quote-factory{max-width:650px;margin-top:16px}.quote-factory .el-select{width:100%}.history .el-pagination{margin-top:16px;max-width:100%;overflow-x:auto}@media(max-width:700px){.goods-item{grid-template-columns:minmax(0,1fr);padding:16px}.quote-page{padding:12px}}
.goods-item{position:relative;padding-top:36px}.goods-item .remove-goods{position:absolute;top:4px;right:6px;width:28px;height:28px;padding:0;font-size:24px;line-height:1}
</style>
