import assert from 'node:assert/strict'
import {randomInt, randomUUID} from 'node:crypto'
import {api, login, sql} from './local-test-client.mjs'

assert.equal(process.env.TEST_API_BASE_URL, 'http://127.0.0.1:8096')
assert.equal(process.env.TEST_MYSQL_PORT, '3323')
assert.equal(process.env.TEST_REDIS_PORT, '6396')
assert.equal(sql('SELECT @@port'), '3323')
const admin = await login()
const suffix = String(Date.now()).slice(-8)
const date = new Intl.DateTimeFormat('sv-SE', {timeZone:'Asia/Shanghai'}).format(new Date())
async function request(path, body, token = admin) {
  const response = await api(path, token, body ? 'POST' : 'GET', body)
  assert.equal(response.code, 200, path + ': ' + response.msg)
  return response
}
async function create(path, body) {
  const row = await request(path, body)
  const id = String(row.id ?? row.factoryId ?? row.data?.id)
  assert.match(id, /^\d+$/)
  return id
}

const factoryId = await create('/metal/factory', {factoryName:'欠料验收'+suffix, area:'1', address:'本地隔离验收'})
const local = (path, fields) => create(path, {factoryId, ...fields})
const metalTypeId = await local('/metal/metal-types', {name:'测试金属'})
const processId = await local('/metal/process', {name:'收尾'})
const lineId = await local('/metal/production-line', {name:'验收线', code:'L'+suffix, productIds:[]})
const productId = await local('/metal/product', {name:'测试环', code:'P'+suffix, lineId, metalTypeId, productType:'环', dimensions:{outerDiameter:'12', innerDiameter:'10', thickness:'2'}, processes:[{processId, loss:'5', lossUnit:'PERCENT', measurementMode:'PIECE'}], storageConfiguration:{steps:[{processId, outputCategory:'PRODUCT', measurementMode:'PIECE'}]}})
const materialId = await local('/metal/material', {name:'测试粉料', code:'M'+suffix, metalTypeId, storageConfiguration:{form:'POWDER', measurementMode:'WEIGHT'}})
const customerId = await local('/metal/customer', {requestId:randomUUID(), name:'验收客户', companyName:'验收公司', address:'本地', contactName:'测试人', contactPhone:'13812345678'})
const warehouseId = await local('/metal/storage-warehouses', {requestId:randomUUID(), name:'原料库', status:'0', sortOrder:1})
const menus = (await request('/metal/options/menus')).data
const menuIds = menus.filter(m => ['metal:warehouse-order:accept','metal:warehouse-order:receive','metal:inventory:list'].includes(m.perms)).map(m => m.id)
const role = await local('/system/role', {roleName:'领料及复验', roleSort:1, status:'0', menuIds})
const phone = String(randomInt(13300000000,13399999999)), password = randomUUID()
const reviewerId = await local('/system/user', {roleIds:[role], phonenumber:phone, nickName:'验收人员', password, status:'0'})
const reviewer = await login(phone,password)
const base = '/metal/storage-orders'
async function draft(type,lines,extra={}) {
  return (await request(base,{factoryId, type, warehouseIds:[warehouseId], reviewerId, date, requestId:randomUUID(), lines,...extra})).data
}
async function action(doc, name, fields={}, token=admin) {
  return (await request(base+'/'+doc.id+'/'+name,{factoryId,version:doc.version,requestId:randomUUID(),...fields},token)).data
}
async function review(doc) {
  return action(doc,'review',{reviewRound:doc.reviewRound,lines:doc.lines.map(l=>({id:l.id,actualNetWeight:l.netWeight}))},reviewer)
}
const account='/metal/storage-inventory/customer-account/'
const filters='?factoryId='+factoryId+'&warehouseId='+warehouseId+'&customerId='+customerId
const grouped = filters+'&byMetal=true'
const opening=(await request(account+'summary'+grouped)).data
assert.deepEqual(opening.rows,[])
assert.equal(opening.total,0)
assert.deepEqual((await request(account+'detail/export'+filters)).data,[])
const inboundBody={factoryId,type:'RAW_IN',warehouseIds:[warehouseId],reviewerId,date,requestId:randomUUID(),lines:[{warehouseId,materialId,ownerId:'0',category:'RAW',form:'POWDER',measurementMode:'WEIGHT',netWeight:'10'}]}
const drafts=await Promise.all([1,2].map(()=>request(base,inboundBody)))
assert.equal(drafts[0].data.id,drafts[1].data.id)
const initial=await review(await action(drafts[0].data,'submit'))
for(const endpoint of ['summary','summary/export','detail','detail/export']){
  const staleReport=await api(account+endpoint+filters+'&ledgerVersion='+opening.ledgerVersion,admin)
  assert.equal(staleReport.code,409)
}
const stockId = String(initial.lines[0].stockId)
assert.match(stockId,/^\d+$/)
const businessTables=['metal_storage_stock','metal_storage_ownership','metal_storage_debt','metal_storage_debt_settlement','metal_storage_document','metal_storage_review_task','metal_storage_entry','metal_stock_reservation','metal_storage_batch_slice','metal_storage_batch_slice_owner']
function accountingSnapshot(){
  return businessTables.map(table=>sql('SELECT * FROM '+table+' WHERE factory_id='+factoryId+' ORDER BY 1,2'))
}
const beforeOpening=accountingSnapshot()
const orderInput={factoryId,requestId:randomUUID(),customerId,ownerId:reviewerId,orderDate:date,processingType:'SHORTAGE_CUSTOM',shortageMaterials:[{materialId,netWeight:'25.50'}],lineId,products:[{productId,quantity:1,processes:[{processId}]}]}
const order = (await request('/metal/production-order',orderInput)).data
const repeated=(await request('/metal/production-order',orderInput)).data
assert.equal(repeated.id,order.id)
assert.deepEqual(accountingSnapshot(),beforeOpening)
assert.match(String(order.id),/^\d+$/)
async function balances(label,expected) {
  const stock = Number(sql('SELECT net_weight FROM metal_storage_stock WHERE id='+stockId+' AND factory_id='+factoryId))
  const rights = owner => Number(sql('SELECT COALESCE(SUM(weight),0) FROM metal_storage_ownership WHERE stock_id='+stockId+' AND owner_id='+owner))
  const debts = (await request('/metal/material-debts/list?factoryId='+factoryId+'&orderId='+order.id)).rows
  const advance = debts.filter(d=>d.debtKind==='ADVANCE').reduce((n,d)=>n+Number(d.remainingWeight),0)
  const actual = [stock,rights(0),rights(customerId),advance]
  assert.deepEqual(actual,expected,label)
  console.log(label,actual.join(' / '))
}
console.log('factory',factoryId,'order',order.orderNo || order.number || order.id,'material',materialId)
await balances('开单',[10,10,0,0])
const recorded=(await request('/metal/production-order/'+order.id+'?factoryId='+factoryId)).data.shortageMaterials
assert.equal(recorded.length,1)
assert.equal(recorded[0].materialId,materialId)
assert.equal(recorded[0].netWeight,'25.50')
assert.equal(Number(sql('SELECT COUNT(*) FROM metal_storage_document WHERE factory_id='+factoryId+' AND order_id='+order.id)),0)
const orderPath='/metal/production-order/'+order.id
const edit={version:order.version,explicitItemIds:true,data:{...orderInput,requestId:randomUUID(),shortageMaterials:[{materialId,netWeight:'48.75'}]}}
const changed=await api(orderPath,admin,'PUT',edit)
assert.equal(changed.code,200,changed.msg)
assert.equal((await api(orderPath,admin,'PUT',edit)).code,200)
const stale=await api(orderPath,admin,'PUT',{...edit,data:{...edit.data,requestId:randomUUID()}})
assert.equal(stale.code,409)
const updated=(await request(orderPath+'?factoryId='+factoryId)).data
assert.equal(updated.shortageMaterials[0].netWeight,'48.75')
assert.deepEqual(accountingSnapshot(),beforeOpening)
console.log('开单、编辑、重试与版本冲突后 10 张仓储表逐行一致')
const item = (await request('/metal/production-order/'+order.id+'/flow?factoryId='+factoryId)).data.items[0]
const stockSliceId = sql('SELECT id FROM metal_storage_batch_slice WHERE stock_id='+stockId+' AND factory_id='+factoryId)
assert.match(stockSliceId,/^\d+$/)
const context = {factoryId, type:'PRODUCTION_OUT', executionMode:'NEW', customerId, processorId:reviewerId, orderId:order.id, orderItemId:item.id, orderStepId:item.steps[0].id}
const lines = [{reservationLineId:randomUUID(),warehouseId,stockId,stockSliceId,netWeight:'6',measurementMode:'WEIGHT',allocations:[{ownerId:'0',weight:'6'}]}]
const claims=[randomUUID(),randomUUID()].map(sessionId=>({...context,lines,sessionId,requestId:randomUUID(),reservationVersion:0}))
const claimsResult=await Promise.all(claims.map(body=>api(base+'/reservations',admin,'POST',body)))
assert.equal(claimsResult.filter(r=>r.code===200).length,1,'10 g 可用库存，两次各占用 6 g 只能成功一次')
const winner=claimsResult.findIndex(r=>r.code===200)
const sessionId=claims[winner].sessionId,held=claimsResult[winner].data
await balances('并发占用后仍未过账',[10,10,0,0])
const reservation = {sessionId, reservationVersion:held.version}
const issue = await draft(context.type,held.lines,{...context,executionMode:'EXISTING',executionId:held.executionId,batchId:held.batchId,...reservation})
const pending = await action(issue,'submit',reservation)
await balances('领料待复验',[10,10,0,0])
const reviewUrl=base+'/'+pending.id+'/review'
const reviewBody={factoryId,version:pending.version,reviewRound:pending.reviewRound,requestId:randomUUID(),lines:pending.lines.map(l=>({id:l.id,actualNetWeight:l.netWeight}))}
const reviews=await Promise.all([1,2,3].map(()=>api(reviewUrl,reviewer,'POST',reviewBody)))
assert.deepEqual(reviews.map(r=>r.code),[200,200,200])
const posted=reviews[0].data
assert.ok(reviews.every(r=>r.data.id===posted.id && r.data.version===posted.version))
assert.equal((await api(reviewUrl,reviewer,'POST',{...reviewBody,reviewRound:999})).code,409)
assert.equal((await api(reviewUrl,reviewer,'POST',{...reviewBody,requestId:randomUUID()})).code,409)
await balances('领料已过账',[4,4,0,6])
const summary=(await request(account+'summary'+filters)).data
assert.equal(summary.total,1,'未持有库存、有欠料的客户也须列出')
assert.equal(Number(summary.rows[0].held),0)
assert.equal(Number(summary.rows[0].due),6)
assert.deepEqual((await request(account+'summary/export'+filters)).data,summary.rows)
const reverseUrl=base+'/'+posted.id+'/reverse'
const reverseBody={factoryId,version:posted.version,reviewerId,reason:'隔离验收冲销领料',requestId:randomUUID()}
const reverserRole=await local('/system/role',{roleName:'冲销经办',roleSort:2,status:'0',menuIds:menus.filter(m=>m.perms==='metal:warehouse-order:reverse').map(m=>m.id)})
const operatorPhone=String(randomInt(13400000000,13499999999))
await local('/system/user',{roleIds:[reverserRole],phonenumber:operatorPhone,nickName:'第二经办人',password,status:'0'})
const operator=await login(operatorPhone,password)
const attempts=[[reverseBody,admin],[{...reverseBody,requestId:randomUUID()},operator]]
const candidates=await Promise.all(attempts.map(([body,token])=>api(reverseUrl,token,'POST',body)))
assert.deepEqual(candidates.map(r=>r.code).sort(),[200,409],'同一原单只允许一个待复验冲销申请')
const reversal=candidates.find(r=>r.code===200).data
const [acceptedBody,acceptedToken]=attempts[candidates.findIndex(r=>r.code===200)]
assert.equal((await request(reverseUrl,acceptedBody,acceptedToken)).data.id,reversal.id)
assert.equal(Number(sql("SELECT COUNT(*) FROM metal_storage_document WHERE factory_id="+factoryId+" AND type='REVERSAL'")),1)
const reversed = await review(reversal.status==='DRAFT'?await action(reversal,'submit'):reversal)
await balances('冲销已过账',[10,10,0,0])
console.log('warehouse documents',initial.number,posted.number,reversed.number)

assert.equal((await request(account+'summary'+filters)).data.total,0)
const history=(await request(account+'detail/export'+filters)).data
assert.deepEqual(history.map(row=>row.number),[reversed.number,posted.number])
assert.deepEqual(history.map(row=>Number(row.weight)),[-6,6])
assert.equal(history[0].relatedNumber,posted.number)

const secondMetal = await local('/metal/metal-types',{name:'第二测试金属'})
const inbound = []
for(const [index,type,weight] of [[1,metalTypeId,'3'],[2,metalTypeId,'4'],[3,secondMetal,'5']]){
  const id=await local('/metal/material',{name:'分类粉料'+index,code:'T'+index+suffix,metalTypeId:type,storageConfiguration:{form:'POWDER',measurementMode:'WEIGHT'}})
  inbound.push({warehouseId,materialId:id,ownerId:customerId,category:'RAW',form:'POWDER',measurementMode:'WEIGHT',netWeight:weight})
}
const submitted=await action(await draft('RAW_IN',inbound),'submit')
const decision={factoryId,version:submitted.version,reviewRound:submitted.reviewRound}
const decisions=await Promise.all([
  api(base+'/'+submitted.id+'/review',reviewer,'POST',{...decision,requestId:randomUUID(),lines:submitted.lines.map(l=>({id:l.id,actualNetWeight:l.netWeight}))}),
  api(base+'/'+submitted.id+'/return',reviewer,'POST',{...decision,requestId:randomUUID(),reason:'并发退回测试'})
])
assert.deepEqual(decisions.map(r=>r.code).sort(),[200,409])
const deposit=decisions[0].code===200 ? decisions[0].data : await review(await action(decisions[1].data,'submit'))
const totals=(await request(account+'summary'+grouped)).data.rows
assert.equal(totals.length,2)
assert.deepEqual(Object.fromEntries(totals.map(r=>[r.metalTypeId,Number(r.held)])),{[metalTypeId]:7,[secondMetal]:5})
assert.ok(totals.every(r=>Number(r.due)===0 && Number(r.owed)===0 && r.pieces===null))
assert.deepEqual((await request(account+'summary/export'+grouped)).data,totals)
const movements=(await request(account+'detail/export'+filters+'&metalTypeId='+metalTypeId)).data
assert.equal(movements.filter(r=>r.number===deposit.number).length,2)
assert.ok(movements.every(r=>r.metalType==='测试金属'))
console.log('分类入库',deposit.number,'同类合计 7 g，另一类 5 g')
const materialRows=(await request(account+'summary'+filters)).data.rows
for(const material of materialRows){
  assert.ok(material.groupStockId)
  const exact=filters+'&groupStockId='+material.groupStockId
  const detail=(await request(account+'detail'+exact)).data
  assert.equal(detail.total,1)
  assert.equal(detail.rows[0].code,material.code)
  assert.deepEqual((await request(account+'detail/export'+exact)).data,detail.rows)
}

const beyond=(await request(account+'summary'+grouped+'&pageNum=2')).data
assert.equal(beyond.total,totals.length)
assert.deepEqual(beyond.rows,[])
const restricted=(await request(account+'summary'+grouped,undefined,reviewer)).data
assert.equal(restricted.total,totals.length)
assert.ok(restricted.rows.every(row=>['owed','owedPieces','due','duePieces'].every(key=>!(key in row))))
