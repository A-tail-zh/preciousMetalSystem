import assert from 'node:assert/strict'
import {randomUUID,randomInt} from 'node:crypto'
import {api,login} from './local-test-client.mjs'
assert.equal(process.env.TEST_API_BASE_URL,'http://127.0.0.1:8096')
assert.equal(process.env.TEST_MYSQL_PORT,'3323')
assert.equal(process.env.TEST_REDIS_PORT,'6396')
const admin=await login(), suffix=String(Date.now()).slice(-7)
async function call(path,body,token=admin,method=body?'POST':'GET'){
 const result=await api(path,token,method,body)
 assert.equal(result.code,200,path+' '+result.msg)
 return result
}
async function create(path,body){
 const result=await call(path,body)
 const id=result.id??result.factoryId??result.data?.id
 assert.ok(id,path+' missing id')
 return String(id)
}
const factoryId=await create('/metal/factory',{factoryName:'验收工厂'+suffix,area:'1',address:'本地验收',productionLineIds:[]})
const params='?factoryId='+factoryId
const other=await create('/metal/factory',{factoryName:'隔离对照厂'+suffix,area:'1',address:'本地验收',productionLineIds:[]})
const date=new Intl.DateTimeFormat('sv-SE',{timeZone:'Asia/Shanghai'}).format(new Date())
const menu=(await call('/metal/options/menus')).data
const menuIds=['metal:warehouse-order:receive','metal:warehouse-order:accept'].map(perm=>{const row=menu.find(m=>m.perms===perm);assert.ok(row,perm);return row.id})
const role=await create('/system/role',{factoryId,status:'0',roleName:'仓储复验',roleSort:1,menuIds})
assert.ok((await call('/metal/options/roles'+params)).data.some(r=>String(r.id)===role))
const phone=String(randomInt(13100000000,13199999999)),password=randomUUID()
const reviewerId=await create('/system/user',{factoryId,roleIds:[role],status:'0',phonenumber:phone,nickName:'验收人员',password})
assert.deepEqual((await call('/system/user/'+reviewerId)).data.roleIds.map(String),[role])
assert.ok(!(await call('/metal/options/roles?factoryId='+other)).data.some(r=>String(r.id)===role))
const base='/metal/storage-orders'
assert.ok(!(await call(base+'/options?factoryId='+other)).data.people.some(p=>String(p.id)===reviewerId))
const people=(await call(base+'/options'+params)).data.people
assert.ok(people.some(p=>String(p.id)===reviewerId&&p.canReceive===true&&p.canAccept===true))
const staffAdd=menu.find(m=>m.perms==='system:user:add')
const limitedRole=await create('/system/role',{factoryId,status:'0',roleName:'人员录入',roleSort:2,menuIds:[staffAdd.id]})
const limitedPhone=String(randomInt(13200000000,13299999999))
await create('/system/user',{factoryId,roleIds:[limitedRole],status:'0',phonenumber:limitedPhone,nickName:'人员录入员',password})
const limited=await login(limitedPhone,password)
const assignable=(await call('/metal/options/roles'+params,undefined,limited)).data
assert.ok(assignable.some(r=>String(r.id)===limitedRole))
assert.ok(!assignable.some(r=>String(r.id)===role))
console.log('PASS role, staff and reviewer options')
const processId=await create('/metal/process',{factoryId,name:'验收工序'})
assert.ok((await call('/metal/options/processes'+params)).data.some(p=>String(p.id)===processId&&p.semanticCode==='NORMAL'))
for (const [name, semanticCode] of [['酸洗', 'ACID_WASH'], ['融定', 'SMELTING']]) {
  const id = await create('/metal/process', {factoryId, name})
  const processes = (await call('/metal/options/processes'+params)).data
  assert.equal(processes.find(process => String(process.id) === id)?.semanticCode, semanticCode)
}
const lineId=await create('/metal/production-line',{factoryId,code:'L'+suffix,name:'验收产线',productIds:[]})
assert.ok((await call('/metal/options/lines'+params)).data.some(l=>l.id===lineId))
const metalTypeId=await create('/metal/metal-types',{factoryId,name:'验收金属'})
const productId=await create('/metal/product',{factoryId,lineId,name:'验收产品',code:'P'+suffix,metalTypeId,productType:'环',dimensions:{outerDiameter:'12',innerDiameter:'10',thickness:'2'},processes:[{processId,loss:'1',lossUnit:'PERCENT',measurementMode:'PIECE'}],storageConfiguration:{steps:[{processId,outputCategory:'PRODUCT',measurementMode:'PIECE'}]}})
assert.deepEqual((await call('/metal/product/'+productId)).data.lineNames,['验收产线'])
assert.ok((await call('/metal/production-line/'+lineId)).data.productIds.map(String).includes(productId))
const foreignLine=await create('/metal/production-line',{factoryId:other,code:'X'+suffix,name:'对照产线',productIds:[]})
const details=(await call('/metal/product/'+productId)).data
const candidate={...details,id:undefined,version:undefined,code:'X'+suffix,name:'跨厂用例',lineId:foreignLine}
assert.notEqual((await api('/metal/product',admin,'POST',candidate)).code,200)
await create('/metal/production-line',{factoryId,code:'L2'+suffix,name:'历史第二产线',productIds:[productId]})
const multi=(await call('/metal/product/'+productId)).data
assert.deepEqual(multi.lineNames,['验收产线','历史第二产线'])
await call('/metal/product',{...multi,name:'验收产品（已核对）'},admin,'PUT')
assert.deepEqual((await call('/metal/product/'+productId)).data.lineNames,multi.lineNames)
console.log('PASS untyped process, product route and bidirectional line')
const customerId=await create('/metal/customer',{factoryId,name:'合同损耗客户',companyName:'样本公司',address:'本地',contactName:'验收',contactPhone:'13800000001'})
const setLoss=async loss=>{
 const product=(await call('/metal/product/'+productId)).data
 await call('/metal/product',{...product,processes:product.processes.map(step=>({...step,loss}))},admin,'PUT')
}
await setLoss('5')
const item={lineId,productId,quantity:1,processes:[{processId}]}
const order={factoryId,customerId,ownerId:reviewerId,orderDate:date,processingType:'DIRECT_CUSTOM',products:[item]}
const orderId=await create('/metal/production-order',{...order,requestId:randomUUID()})
const orderPath='/metal/production-order/'+orderId
async function checkLosses(expected){
 const detail=(await call(orderPath+params)).data
 assert.deepEqual(detail.products.map(row=>Number(row.processes[0].loss)),expected)
 return detail
}
async function editProducts(version,products,explicitItemIds){
 const edit={version,explicitItemIds,data:{...order,products,requestId:randomUUID()}}
 await call(orderPath,edit,admin,'PUT')
 await call(orderPath,edit,admin,'PUT')
}
let current=await checkLosses([5])
await setLoss('6')
await editProducts(current.version,[{...item,quantity:2}],undefined)
current=await checkLosses([5])
await editProducts(current.version,[{...item,id:current.products[0].id},item],true)
current=await checkLosses([5,6])
await editProducts(current.version,[item],true)
await checkLosses([6])
console.log('PASS retained, replaced and legacy order items, including edit replay')
const warehouseId=await create('/metal/storage-warehouses',{factoryId,requestId:randomUUID(),name:'验收原料库',sortOrder:0,status:'0'})
const materialId=await create('/metal/material',{factoryId,metalTypeId,name:'验收原料',code:'M'+suffix,storageConfiguration:{form:'POWDER',measurementMode:'WEIGHT'}})
const preparationId=await create('/metal/process',{factoryId,name:'碎料'})
const smeltingId=(await call('/metal/options/processes'+params)).data.find(p=>p.semanticCode==='SMELTING').id
const steps=[
  {processId:preparationId,outputCategory:'RAW',outputMaterialId:materialId,outputForm:'POWDER',measurementMode:'WEIGHT'},
  {processId:smeltingId,outputCategory:'SEMI',measurementMode:'PIECE'},
  {processId,outputCategory:'PRODUCT',measurementMode:'PIECE'}
]
const routed=await create('/metal/product',{...details,id:undefined,version:undefined,lineId,name:'前处理路线产品',code:'R'+suffix,
  processes:steps.map(({processId,measurementMode})=>({processId,measurementMode,loss:'0',lossUnit:'PERCENT'})),storageConfiguration:{steps}})
const savedSteps=(await call('/metal/product/'+routed)).data.storageConfiguration.steps
assert.deepEqual(savedSteps.map(s=>s.outputCategory),['RAW','SEMI','PRODUCT'])
console.log('PASS name-only preparation, smelting and finishing route')
const reviewer=await login(phone,password)
const draft=(await call(base,{factoryId,kind:'IN',type:'RAW_IN',reviewerId,date,warehouseIds:[warehouseId],requestId:randomUUID(),lines:[{warehouseId,materialId,ownerId:'0',category:'RAW',form:'POWDER',measurementMode:'WEIGHT',netWeight:'10'}]})).data
const doc=base+'/'+draft.id
const pending=(await call(doc+'/submit',{factoryId,version:draft.version,requestId:randomUUID()})).data
const body={factoryId,version:pending.version,reviewRound:pending.reviewRound,requestId:randomUUID(),lines:pending.lines.map(l=>({id:l.id,actualNetWeight:'10'}))}
assert.notEqual((await api(doc+'/review',admin,'POST',body)).code,200)
await call(doc+'/review',{...body,requestId:randomUUID()},reviewer)
const final=(await call(doc+params)).data
assert.equal(final.status,'POSTED')
const stock=(await call(base+'/options'+params+'&type=PRODUCTION_OUT')).data.stocks
assert.ok(stock.some(s=>String(s.warehouseId)===warehouseId&&Number(s.netWeight)===10))
const historical=(await call(base,{factoryId,kind:'OUT',type:'SEMI_OUT',reviewerId,date,lines:[],requestId:randomUUID()})).data
assert.equal((await call(base+'/'+historical.id+params)).data.type,'SEMI_OUT')
console.log('PASS assigned reviewer and raw receipt',final.number,'验收工厂'+suffix)

