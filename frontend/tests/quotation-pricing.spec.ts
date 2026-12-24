import {test,expect,type Page,type Locator} from '@playwright/test'
import {productTypes} from '../src/views/metal/master-config'
const names:Record<string,string>={MATERIAL_CUSTOM:'来料定制',DIRECT_CUSTOM:'直接定制',SHORTAGE_CUSTOM:'欠料定制'}
const png=Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVQIHWP4z8DwHwAFgAI/ScLbtAAAAABJRU5ErkJggg==','base64')
async function setup(page:Page,options:{permissions?:string[];factories?:any[];ordinary?:boolean;factoryFailure?:boolean}={}){
 const calls:any[]=[],records:any[]=[{id:'12',quoteNo:'QT-HISTORY',factoryId:'11',factoryName:'工厂A',createTime:'2026-10-01 10:00:00',categories:'铱环',snapshotVersion:1,totalPrice:'1.234567',items:[{category:'铱环',quantity:1,dimensions:{outerDiameter:'4',innerDiameter:'2',height:'1'},unitPrice:'1.234567',totalPrice:'1.234567',rule:{basePrice:'22.65'}}]}],requests=new Map<string,any>()
 const state={unitWeight:'142.24',ruleVersion:0,volumeVersion:0,hold:undefined as Promise<void>|undefined,businessFailure:false,loseResponse:false,contexts:0,contextFailure:false,factoryFailure:options.factoryFailure??false}
 const factories=options.factories??[{id:'11',name:'工厂A'},{id:'22',name:'工厂B'}]
 await page.context().addCookies([{name:'Admin-Token',value:'quote-save-fixture',url:'http://127.0.0.1:5173'}])
 await page.route('**/dev-api/**',async route=>{const req=route.request(),url=new URL(req.url()),path=url.pathname.replace('/dev-api','');let out:any={code:200,data:[],rows:[],total:0}
  if(path==='/getInfo')out={code:200,user:{userId:options.ordinary?2:1,userName:'fixture'},roles:[options.ordinary?'staff':'admin'],permissions:options.permissions??['*:*:*']}
  else if(path==='/getRouters')out.data=[{path:'/metal',component:'Layout',children:[{path:'quotation',component:'metal/quotation/index',meta:{noCache:true}}]}]
  else if(path==='/metal/quotation/factories')out=state.factoryFailure?{code:500,msg:'工厂暂不可用'}:{code:200,data:factories}
  else if(path==='/metal/quotation/context'){state.contexts++;out=state.contextFailure?{code:500,msg:'规则暂不可用'}:{code:200,data:{productTypes,metalTypes:[{id:'1',name:'铱'},{id:'2',name:'铂'}],rules:[{metalTypeId:'1',version:state.ruleVersion,materialPrice:'2.00',materialFeeUnit:'WEIGHT',shortagePrice:'4.00',shortageFeeUnit:'PIECE',metalPrice:'10.00'}],volumeRule:{version:state.volumeVersion},pricingEnabled:true}}}
  else if(path==='/metal/quotation/calculate'){
   const line=req.postDataJSON()
   out.data={unitWeight:state.unitWeight,...(line.processingType?{totalPrice:(Number(state.unitWeight)*line.quantity*Number(line.processingPrice)).toFixed(2)}:{})}
  }
  else if(path==='/metal/quotation/save'){
   const data=req.postDataJSON();calls.push(data);const held=state.hold;state.hold=undefined
   if(state.businessFailure)out={code:500,msg:'理论损耗率填写有误',fieldErrors:[{field:'items[0].lossRate',code:'Invalid',message:'理论损耗率填写有误'}]}
   else if(!requests.has(data.requestId) && data.items.some((item:any)=>item.weight==null && item.expectedUnitWeight!==state.unitWeight)){
    const weightChanges=data.items.flatMap((item:any,index:number)=>item.weight==null && item.expectedUnitWeight!==state.unitWeight
     ? [{index,unitWeight:state.unitWeight,totalPrice:(Number(item.processingPrice)*Number(state.unitWeight)*item.quantity).toFixed(2)}] : [])
    out={code:409,msg:'单件净重已变化，请核对后重新计算',weightChanges}
   }else{
    let saved=requests.get(data.requestId),reused=!!saved
    if(!saved){const content=JSON.stringify([data.factoryId,data.items,state.ruleVersion,state.volumeVersion]);saved=records.find(r=>r.content===content);reused=!!saved
     if(!saved){const items=data.items.map((item:any)=>{
      const unitWeight=Number(item.weight||state.unitWeight), totalWeight=unitWeight*item.quantity
      const lossWeight=Number((totalWeight*Number(item.lossRate)/100).toFixed(2))
      const processingAmount=Number(item.processingPrice)*(item.feeUnit==='PIECE'?item.quantity:totalWeight)
      const materialAmount=item.processingType==='DIRECT_CUSTOM'?(totalWeight+lossWeight)*Number(item.metalPrice):0
      return {...item,category:'铱'+item.productType,metalTypeName:'铱',processingTypeName:names[item.processingType],volume:'6.28',unitWeight:unitWeight.toFixed(2),totalWeight:totalWeight.toFixed(2),lossWeight:lossWeight.toFixed(2),processingAmount:processingAmount.toFixed(2),materialAmount:materialAmount.toFixed(2),totalPrice:(processingAmount+materialAmount).toFixed(2),dimensionFields:[{key:'volume',label:'体积',unit:'cm³'}],rule:{density:'22.65',version:state.ruleVersion},volumeRule:{piValue:'3.14',version:state.volumeVersion}}
     });saved={id:String(records.length+20),quoteNo:'QT-NEW-'+records.length,factoryId:data.factoryId,factoryName:data.factoryId==='11'?'工厂A':'工厂B',createTime:'2026-11-02 10:00:00',snapshotVersion:2,content,items,categories:items.map((i:any)=>i.category).join('、'),totalPrice:items.reduce((sum:number,i:any)=>sum+Number(i.totalPrice),0).toFixed(2)};records.unshift(saved)}requests.set(data.requestId,saved)
    }out.data={...saved,reused}
   }
   if(held)await held
   if(state.loseResponse){state.loseResponse=false;await route.abort('timedout');return}
  }else if(path==='/metal/quotation/orders'){
   const matches=records.filter(r=>(!url.searchParams.get('factoryId')||r.factoryId===url.searchParams.get('factoryId'))&&r.quoteNo.includes(url.searchParams.get('quoteNo')??''));out.rows=matches;out.total=matches.length
  }else if(/\/items\/\d+\/image$/.test(path)){await route.fulfill({contentType:'image/png',body:png});return}
  else if(path.endsWith('/download')){await route.fulfill({contentType:'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',body:Buffer.from('PK workbook fixture')});return}
  else if(path.startsWith('/metal/quotation/orders/'))out.data=records.find(r=>r.id===path.split('/').pop())
  await route.fulfill({json:out})
 });await page.goto('/metal/quotation');await expect(page.locator('.history')).toBeVisible();return{calls,state,records}
}
async function pick(page:Page,root:Locator,label:string,name:string){await root.getByRole('combobox',{name:label,exact:true}).press('ArrowDown');await page.getByRole('option',{name,exact:true}).click()}
async function goods(page:Page,type='来料定制',index=0){
 if(index===0&&await page.getByRole('combobox',{name:'所属工厂',exact:true}).count())await pick(page,page.locator('.quote-factory'),'所属工厂','工厂A')
 const card=page.locator('.goods-item').nth(index);for(const[label,name]of [['加工类型',type],['金属类型','铱'],['产品类型','后热器/模具']])await pick(page,card,label,name)
 for(const[label,value]of [['商品数量','2'],['体积（cm³）','6.28'],['理论损耗率（%）','1']])await card.getByLabel(label,{exact:true}).fill(value)
 await card.getByText('按件',{exact:true}).click()
 await card.getByRole('textbox',{name:/加工.*单价/}).fill('21')
 if(type==='欠料定制')await card.getByRole('textbox',{name:/欠料重量/}).fill('120')
 if(type==='直接定制')await card.getByRole('textbox',{name:/金属单价/}).fill('1')
 await expect(card.getByText(/来料(非)?粉料重量/)).toHaveCount(0)
 return card
}
const calculate=(page:Page)=>page.getByRole('button',{name:'开始计算',exact:true}).click()
const total=(page:Page)=>page.locator('.quote-results .quote-total')
test('history view stays blue and download is green; both actions work',async({page})=>{
 await setup(page)
 await pick(page,page.locator('.quote-factory'),'所属工厂','工厂A')
 const row=page.locator('.history .el-table__row').first(),view=row.getByRole('button',{name:'查看',exact:true}),download=row.getByRole('button',{name:'下载',exact:true})
 await expect(view).toHaveCSS('background-color','rgb(64, 158, 255)')
 await expect(download).toHaveCSS('background-color','rgb(103, 194, 58)')
 await download.hover();await expect(download).toHaveCSS('background-color','rgb(133, 206, 97)')
 const downloaded=page.waitForEvent('download');await download.click();expect((await downloaded).suggestedFilename()).toMatch(/\.xlsx$/)
 await view.click();await expect(page.getByRole('dialog',{name:'历史报价详情'})).toBeVisible()
})
for(const name of Object.values(names))test(name+' automatically saves and shows frozen image, prices and amount',async({page})=>{
 const s=await setup(page);await goods(page,name);await calculate(page);await expect(total(page)).toContainText(name==='直接定制'?'329.32':'42.00');expect(s.calls).toHaveLength(1);expect(Number(s.calls[0].items[0].lossRate)).toBe(1);expect(s.calls[0].items[0]).not.toHaveProperty('lossWeight');expect(s.calls[0].items[0]).not.toHaveProperty('powderWeight');expect(s.calls[0].items[0]).not.toHaveProperty('nonPowderWeight');expect(s.calls[0].items[0].feeUnit).toBe('PIECE');expect(s.calls[0]).toMatchObject({factoryId:'11',items:[{processingType:Object.keys(names).find(k=>names[k]===name),quantity:2}]});await expect(page.locator('.quote-results .el-image img')).toBeVisible();await expect(page.getByRole('button',{name:'保存报价单',exact:true})).toHaveCount(0);await expect(page.locator('.quote-page > .el-alert')).toHaveCount(0);await expect(page.getByRole('button',{name:'刷新规则',exact:true})).toHaveCount(0)
})
test('报价可复用核定单重，手填损耗百分比随商品提交',async({page})=>{
 const {calls}=await setup(page)
 const card=await goods(page,'欠料定制')
 const weight=card.getByLabel('单件理论净重（g）',{exact:true})
 await expect(weight).toHaveValue('142.24')
 await weight.fill('100')
 await card.getByLabel('商品数量',{exact:true}).fill('10')
 await card.getByLabel('理论损耗率（%）',{exact:true}).fill('5')
 await calculate(page);await expect.poll(()=>calls.length).toBe(1)
 const item=calls[0].items[0]
 expect([Number(item.weight),item.quantity,Number(item.lossRate)]).toEqual([100,10,5])
 expect(item).not.toHaveProperty('lossWeight')
})
test('欠料按克报价按成品总重收费，垫料必须大于零且不计材料费',async({page})=>{
 const {calls}=await setup(page)
 const card=await goods(page,'欠料定制')
 await card.getByText('按克',{exact:true}).click()
 await card.getByLabel('单件理论净重（g）',{exact:true}).fill('100')
 await card.getByRole('textbox',{name:/加工.*单价/}).fill('4')
 const advance=card.getByRole('textbox',{name:/欠料重量/})
 for(const value of ['','0']){
  await advance.fill(value)
  await calculate(page)
  await expect(card.locator('.el-form-item__error')).toContainText('预计欠料重量')
  expect(calls).toHaveLength(0)
 }
 await advance.fill('12')
 await calculate(page)
 await expect(total(page)).toContainText('800.00')
 expect(calls[0].items[0]).toMatchObject({feeUnit:'WEIGHT',processingType:'SHORTAGE_CUSTOM',advanceWeight:'12.00'})
})
test('六位损耗百分比提交与报价快照显示保留相同精度',async({page})=>{
 const {calls}=await setup(page)
 const card=await goods(page,'欠料定制')
 await card.getByLabel('理论损耗率（%）',{exact:true}).fill('0.005123')
 await calculate(page)
 await expect.poll(()=>calls.length).toBe(1)
 expect(calls[0].items[0].lossRate).toBe('0.005123')
 await expect(page.locator('.quote-results').getByText('0.005123',{exact:true})).toBeVisible()
})
test('factory is required; single factory and ordinary account are selected automatically',async({page})=>{await setup(page);await expect(page.getByRole('button',{name:'开始计算',exact:true})).toBeDisabled();await goods(page);await expect(page.getByRole('button',{name:'开始计算',exact:true})).toBeEnabled()})
test('ordinary factory is readonly and one-factory quotes save automatically',async({page})=>{const s=await setup(page,{ordinary:true,factories:[{id:'11',name:'工厂A'}]});await expect(page.getByLabel('所属工厂',{exact:true})).toHaveValue('工厂A');await expect(page.getByLabel('所属工厂',{exact:true})).toHaveAttribute('readonly','');await goods(page);await calculate(page);await expect(total(page)).toContainText('42.00');expect(s.calls[0].factoryId).toBe('11')})
test('failed factory loading automatically retries without submitting a draft',async({page})=>{const s=await setup(page,{factoryFailure:true,factories:[{id:'11',name:'工厂A'}]});await expect(page.getByText('工厂加载失败，正在自动重试。',{exact:true})).toBeVisible();s.state.factoryFailure=false;await page.evaluate(()=>window.dispatchEvent(new Event('focus')));await expect(page.getByText('工厂加载失败，正在自动重试。',{exact:true})).toHaveCount(0);await expect(page.getByRole('combobox',{name:'所属工厂',exact:true})).toBeEnabled();await pick(page,page.locator('.quote-factory'),'所属工厂','工厂A');await expect(page.locator('.quote-factory')).toContainText('工厂A');expect(s.calls).toHaveLength(0)})
test('same input reuses a document while a changed input creates another',async({page})=>{const s=await setup(page),card=await goods(page);await calculate(page);await expect(total(page)).toContainText('42.00');const first=s.records[0].id;const response=page.waitForResponse(r=>r.url().endsWith('/metal/quotation/save'));await calculate(page);expect((await(await response).json()).data.reused).toBe(true);await expect(total(page)).toContainText('42.00');await expect(page.locator('.quote-results')).not.toContainText('已复用原报价');expect(s.records[0].id).toBe(first);expect(s.records).toHaveLength(2);await card.getByLabel('理论损耗率（%）',{exact:true}).fill('2');await expect(page.locator('.quote-results')).toHaveCount(0);await calculate(page);await expect(total(page)).toBeVisible();expect(s.records).toHaveLength(3);expect(s.calls[2].requestId).not.toBe(s.calls[1].requestId)})
test('field validation errors mark the product and preserve its values for another attempt',async({page})=>{const s=await setup(page),card=await goods(page);s.state.businessFailure=true;await calculate(page);await expect(card.locator('.el-form-item__error')).toContainText('理论损耗率填写有误');s.state.businessFailure=false;await calculate(page);await expect(total(page)).toContainText('42.00');expect(s.calls[1].items).toEqual(s.calls[0].items);await expect(card.getByLabel('理论损耗率（%）',{exact:true})).toHaveValue('1')})
test('lost response retries original request and does not create a duplicate',async({page})=>{const s=await setup(page);await goods(page);s.state.loseResponse=true;await calculate(page);await expect(page.getByRole('button',{name:'开始计算',exact:true})).toBeEnabled();await calculate(page);await expect(total(page)).toContainText('42.00');expect(s.calls[0]).toEqual(s.calls[1]);expect(s.records).toHaveLength(2)})
test('lost first response is recovered with the same UUID even when rules change',async({page})=>{const s=await setup(page);await goods(page);s.state.loseResponse=true;await calculate(page);await expect(page.getByRole('button',{name:'开始计算',exact:true})).toBeEnabled();s.state.ruleVersion++;await page.evaluate(()=>window.dispatchEvent(new Event('focus')));await expect(total(page)).toContainText('42.00');expect(s.calls).toHaveLength(2);expect(s.calls[0]).toEqual(s.calls[1]);expect(s.records).toHaveLength(2)})
test('multiple items are sent once as one quote',async({page})=>{const s=await setup(page);await goods(page);await page.getByRole('button',{name:'添加商品',exact:true}).click();await goods(page,'欠料定制',1);await calculate(page);await expect(total(page)).toContainText('84.00');expect(s.calls).toHaveLength(1);expect(s.calls[0].items).toHaveLength(2)})
test('refresh updates the draft weight and preserves the open historical quote',async({page})=>{
 const s=await setup(page),card=await goods(page)
 await calculate(page)
 await expect(total(page)).toContainText('42.00')
 await page.locator('.history .el-table__row').filter({hasText:'QT-NEW-1'}).getByRole('button',{name:'查看',exact:true}).click()
 const dialog=page.getByRole('dialog',{name:'历史报价详情'})
 s.state.ruleVersion++
 s.state.unitWeight='100.00'
 await page.evaluate(()=>window.dispatchEvent(new Event('focus')))
 await expect(card.getByLabel('单件理论净重（g）',{exact:true})).toHaveValue('100.00')
 await expect(dialog).toContainText('142.24')
 expect(s.calls).toHaveLength(1)
 expect(s.records).toHaveLength(2)
})
test('periodic refresh of changed public parameters leaves one saved quote',async({page})=>{
 await page.clock.install()
 const s=await setup(page),card=await goods(page)
 await calculate(page)
 await expect(total(page)).toBeVisible()
 await page.clock.fastForward(15000)
 s.state.volumeVersion++
 s.state.unitWeight='200.00'
 await page.clock.fastForward(15000)
 await expect(card.getByLabel('单件理论净重（g）',{exact:true})).toHaveValue('200.00')
 expect(s.calls).toHaveLength(1)
 expect(s.records).toHaveLength(2)
})
test('manual weight survives density refresh and is saved as entered',async({page})=>{
 const s=await setup(page),card=await goods(page)
 const weight=card.getByLabel('单件理论净重（g）',{exact:true})
 await expect(weight).toHaveValue('142.24')
 await weight.fill('128')
 await weight.press('Tab')
 s.state.ruleVersion++
 s.state.unitWeight='100.00'
 const refreshed=page.waitForResponse(r=>r.url().includes('/metal/quotation/context'))
 await page.evaluate(()=>window.dispatchEvent(new Event('focus')))
 await refreshed
 await expect(weight).toHaveValue('128.00')
 expect(s.calls).toHaveLength(0)
 await calculate(page)
 await expect(total(page)).toBeVisible()
 expect(s.calls[0].items[0].weight).toBe('128.00')
 expect(s.records[0].items[0].unitWeight).toBe('128.00')
})
test('a stale automatic weight requires explicit confirmation of the new weight and price',async({page})=>{
 const s=await setup(page),card=await goods(page)
 await card.getByText('按克',{exact:true}).click()
 const weight=card.getByLabel('单件理论净重（g）',{exact:true})
 await expect(weight).toHaveValue('142.24')
 s.state.unitWeight='100.00'
 await calculate(page)
 await expect(weight).toHaveValue('100.00')
 await expect(page.getByText(/400\.00/).first()).toBeVisible()
 expect(s.records).toHaveLength(1)
 expect(s.calls[0].items[0]).toMatchObject({expectedUnitWeight:'142.24'})
 expect(s.calls[0].items[0]).not.toHaveProperty('weight')
 s.state.unitWeight='150.00'
 s.state.ruleVersion++
 await page.evaluate(()=>window.dispatchEvent(new Event('focus')))
 await expect(weight).toHaveValue('150.00')
 await expect(page.getByText(/600\.00/).first()).toBeVisible()
 expect(s.calls).toHaveLength(1)
 await calculate(page)
 await expect(total(page)).toContainText('600.00')
 expect(s.calls[1].items[0].expectedUnitWeight).toBe('150.00')
 expect(s.records).toHaveLength(2)
})
test('two products show all six server validation errors next to their fields',async({page})=>{
 const s=await setup(page)
 await goods(page,'直接定制')
 await page.getByRole('button',{name:'添加商品',exact:true}).click()
 await goods(page,'欠料定制',1)
 const errors=['feeUnit','processingPrice','metalPrice','feeUnit','processingPrice','advanceWeight'].map((key,i)=>({
  field:'items['+Math.floor(i/3)+'].'+key,code:'REQUIRED',message:'请填写第'+(i+1)+'个必填项'
 }))
 await page.route('**/metal/quotation/save',route=>route.fulfill({json:{code:400,msg:'请填写必填项',fieldErrors:errors}}))
 await calculate(page)
 for(const [i,e] of errors.entries()){
  const form=page.locator('.goods-item').nth(Math.floor(i/3))
  await expect(form.locator('.el-form-item__error').filter({hasText:e.message})).toBeVisible()
 }
 expect(s.records).toHaveLength(1)
})
test('unfinished drafts do not automatically submit',async({page})=>{const s=await setup(page);await expect(page.getByRole('combobox',{name:'所属工厂',exact:true})).toBeEnabled();await pick(page,page.locator('.quote-factory'),'所属工厂','工厂A');await expect.poll(()=>s.state.contexts).toBe(1);await page.getByLabel('商品数量',{exact:true}).fill('3');s.state.ruleVersion++;await page.evaluate(()=>window.dispatchEvent(new Event('focus')));await expect.poll(()=>s.state.contexts).toBeGreaterThan(1);expect(s.calls).toHaveLength(0);await expect(page.locator('.el-form-item__error')).toHaveCount(0)})
test('rule changes during an unresolved save leave the original request as the only save',async({page})=>{const s=await setup(page);await goods(page);let release!:()=>void;s.state.hold=new Promise<void>(r=>release=r);await calculate(page);await expect.poll(()=>s.calls.length).toBe(1);s.state.ruleVersion++;const before=s.state.contexts;await page.evaluate(()=>window.dispatchEvent(new Event('focus')));await expect.poll(()=>s.state.contexts).toBe(before+1);expect(s.calls).toHaveLength(1);release();await expect(total(page)).toContainText('42.00');expect(s.calls).toHaveLength(1);expect(s.records).toHaveLength(2)})
for(const action of ['leave','account'])test('late saved response is ignored after '+action,async({page})=>{const s=await setup(page);await goods(page);let release!:()=>void;s.state.hold=new Promise<void>(r=>release=r);await calculate(page);await expect.poll(()=>s.calls.length).toBe(1);if(action==='leave')await page.evaluate(async()=>{await(document.querySelector('#app')as any).__vue_app__.config.globalProperties.$router.push('/404')});else await page.evaluate(()=>{(document.querySelector('#app')as any).__vue_app__.config.globalProperties.$pinia._s.get('user').permissions=[]});const response=page.waitForResponse(r=>r.url().endsWith('/metal/quotation/save'));release();await response;await page.evaluate(()=>new Promise(r=>requestAnimationFrame(()=>requestAnimationFrame(()=>r(null)))));await expect(page.locator('.quote-results')).toHaveCount(0)})
test('list-only account cannot initiate saves',async({page})=>{const s=await setup(page,{permissions:['metal:quotation:list']});await expect(page.getByRole('button',{name:'开始计算',exact:true})).toBeDisabled();s.state.ruleVersion++;await page.evaluate(()=>window.dispatchEvent(new Event('focus')));expect(s.calls).toHaveLength(0);await page.getByRole('combobox',{name:'所属工厂',exact:true}).press('ArrowDown');await page.getByRole('option',{name:'工厂A',exact:true}).click();await expect(page.locator('.history')).toContainText('QT-HISTORY')})
test('historical list filters and downloads legacy snapshots',async({page})=>{await setup(page);await page.getByRole('combobox',{name:'所属工厂',exact:true}).press('ArrowDown');await page.getByRole('option',{name:'工厂A',exact:true}).click();await page.getByLabel('历史报价单号',{exact:true}).fill('QT-HISTORY');await page.getByRole('button',{name:'查询',exact:true}).click();const row=page.locator('.history .el-table__row').filter({hasText:'QT-HISTORY'});await row.getByRole('button',{name:'查看',exact:true}).click();const dialog=page.getByRole('dialog',{name:'历史报价详情'});await expect(dialog).toContainText('1.23');const [download]=await Promise.all([page.waitForEvent('download'),dialog.getByRole('button',{name:'下载报价单',exact:true}).click()]);expect(download.suggestedFilename()).toBe('QT-HISTORY.xlsx')})
for(const width of [1920,1440,768,390])test('saved quote, dimensions and history fit at '+width,async({page})=>{await page.setViewportSize({width,height:1000});await setup(page);await goods(page);await calculate(page);await expect(total(page)).toContainText('42.00');await expect(page.locator('.quote-results .el-image img')).toBeVisible();expect(await page.locator('.quote-page').evaluate(e=>e.scrollWidth<=e.clientWidth+1)).toBeTruthy();await page.screenshot({path:'../.runtime/quotation-save/layout-'+width+'.png',fullPage:true})})

test('报价按单位带入规则价格，改本单单价后切换类别重新取价',async({page})=>{
 await setup(page)
 await pick(page,page.locator('.quote-factory'),'所属工厂','工厂A')
 const card=page.locator('.goods-item'),price=card.getByRole('textbox',{name:/加工单价/})
 await pick(page,card,'加工类型','直接定制')
 await pick(page,card,'金属类型','铱')
 await expect(price).toHaveValue('2.00')
 await expect(card.getByLabel('金属单价（元/g）')).toHaveValue('10.00')
 await price.fill('7')
 await card.getByText('按件',{exact:true}).click()
 await expect(price).toHaveValue('')
 await pick(page,card,'加工类型','欠料定制')
 await expect(price).toHaveValue('4.00')
 await expect(card.getByLabel('金属单价（元/g）')).toHaveCount(0)
 await pick(page,card,'金属类型','铂')
 await expect(price).toHaveValue('')
})

test('薄环报价的壁厚在失焦、计算和保存后保留三位小数',async({page})=>{
 const {calls}=await setup(page)
 await pick(page,page.locator('.quote-factory'),'所属工厂','工厂A')
 const card=page.locator('.goods-item')
 for(const [label,value] of [['加工类型','来料定制'],['金属类型','铱'],['产品类型','环形靶材/环']])await pick(page,card,label,value)
 for(const [label,value] of [['内径（cm）','56'],['壁厚（cm）','0.005'],['厚度（cm）','1'],['商品数量','1'],['理论损耗率（%）','5']])await card.getByLabel(label,{exact:true}).fill(value)
 expect(Number(await card.getByLabel('壁厚（cm）',{exact:true}).inputValue())).toBe(0.005)
 expect(Number(await card.getByLabel('外径（cm）',{exact:true}).inputValue())).toBe(56.01)
 await expect(card.getByLabel('单件理论净重（g）',{exact:true})).not.toHaveValue('')
 await calculate(page)
 await expect.poll(()=>calls.length).toBe(1)
 const dimensions=calls[0].items[0].dimensions
 expect([dimensions.innerDiameter,dimensions.wallThickness,dimensions.outerDiameter,dimensions.thickness].map(Number)).toEqual([56,0.005,56.01,1])
})
