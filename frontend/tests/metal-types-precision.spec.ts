import {test,expect,type Page,type Locator} from '@playwright/test'
import {roundDecimal,decimalText,businessValue} from '../src/utils/business-decimal'
async function setup(page:Page,path='/metal/quote-rule',permissions=['*:*:*']){
 const metals=[{id:'1',name:'铱'},{id:'2',name:'铂'}],rules:any[]=[{metalTypeId:'1',metalTypeName:'铱',density:'22.65',piValue:'3.14',materialPrice:'1.00',materialFeeUnit:'WEIGHT',shortageFeeUnit:'WEIGHT',shortagePrice:'3.00',metalPrice:'4.00',version:0},{metalTypeId:'2',metalTypeName:'铂',density:'21.46',piValue:null,version:0,configured:0}],posts:any[]=[]
 await page.context().addCookies([{name:'Admin-Token',value:'metal-precision-test',url:'http://127.0.0.1:5173'}])
 await page.route('**/dev-api/**',async route=>{const req=route.request(),p=new URL(req.url()).pathname.replace('/dev-api','');let body:any={code:200,data:[],rows:[],total:0}
 if(p==='/getInfo')body={code:200,user:{userId:2,userName:'tester',factoryId:'11'},roles:['staff'],permissions}
 else if(p==='/getRouters')body.data=[{path:'/metal',component:'Layout',children:[{path:'quote-rule',component:'metal/quote-rule/index'},{path:'quotation',component:'metal/quotation/index'},{path:'product',component:'metal/product/index'},{path:'material',component:'metal/material/index'}]}]
 else if(p==='/metal/options/factories')body.data=[{id:'11',name:'报价测试工厂'}]
 else if(p==='/metal/options/lines')body.data=[{id:'8',name:'测试产线'}]
 else if(p==='/metal/options/processes')body.data=[{id:'12',name:'成型'}]
 else if(p==='/metal/metal-types'){if(req.method()==='POST'){posts.push({path:p,data:req.postDataJSON()});metals.push({id:'3',name:req.postDataJSON().name.trim()});rules.push({metalTypeId:'3',metalTypeName:req.postDataJSON().name,density:req.postDataJSON().density,version:1,configured:0});body.id='3'}else body.data=metals.map(m=>({...m,density:rules.find(r=>r.metalTypeId===m.id)?.density,densityVersion:rules.find(r=>r.metalTypeId===m.id)?.version??0}))}
 else if(p==='/metal/metal-types/1/density'&&req.method()==='PUT'){
  const data=req.postDataJSON(),row=rules[0]
  if(data.version!==row.version)body={code:409,msg:'金属密度配置已被修改，请刷新后重试'}
  else Object.assign(row,{density:data.density,version:row.version+1})
 }
 else if(p==='/metal/material'&&req.method()==='POST'){
  const data=req.postDataJSON();posts.push({path:p,data})
  if(data.density!=null&&data.densityVersion!==rules[0].version)body={code:409,msg:'金属密度配置已被修改，请刷新后重试'}
  else body.id='20'
 }
 else if(p==='/metal/volume-rule'){if(req.method()==='PUT')posts.push({path:p,data:req.postDataJSON()});body.data={piValue:'3.14',curvedBottomFactor:'1.03',version:0}}
 else if(p==='/metal/quote-rule/list')body.data=rules
 else if(p==='/metal/product/calculation-rule')body.data=metals.map(m=>({metalTypeId:m.id,metalTypeName:m.name,factoryId:'11',density:rules.find(r=>r.metalTypeId===m.id)?.density??null,version:rules.find(r=>r.metalTypeId===m.id)?.version??0}))
 else if(p==='/metal/quote-rule'&&req.method()==='PUT'){posts.push({path:p,data:req.postDataJSON()});const data=req.postDataJSON(),row=rules.find(r=>r.metalTypeId===data.metalTypeId);if(row)Object.assign(row,data,{configured:1,version:data.version+1});else rules.push({...data,metalTypeName:metals.find(m=>m.id===data.metalTypeId)?.name,configured:1,version:data.version+1})}
 else if(p.startsWith('/metal/quote-rule/')&&req.method()==='DELETE'){const data=req.postDataJSON();posts.push({path:p,data});Object.assign(rules.find(r=>r.metalTypeId===p.split('/').pop())!,{configured:0,density:null,version:data.version+1})}
 else if(p==='/metal/quotation/factories')body.data=[{id:'11',name:'报价测试工厂'}]
 else if(p==='/metal/quotation/orders'){body.rows=[];body.total=0}
 else if(p==='/metal/quotation/save'){posts.push({path:p,data:req.postDataJSON()});body.data={id:'9',quoteNo:'QT-MOCK',factoryName:'报价测试工厂',createTime:'2026-11-02 10:00:00',snapshotVersion:2,totalPrice:'42.00',items:req.postDataJSON().items.map((item:any)=>({...item,category:'铱'+item.productType,processingTypeName:'欠料定制',volume:'6.28',unitWeight:'142.24',totalWeight:'284.48',totalPrice:'42.00'}))}}
 else if(p==='/metal/quotation/context')body.data={metalTypes:metals,rules,pricingEnabled:false}
 else if(p==='/metal/quotation/calculate'){posts.push({path:p,data:req.postDataJSON()});body.data={metalTypeName:'铱',metalTypeId:'1',productType:'杆',quantity:2,dimensions:{innerDiameter:'0.00',outerDiameter:'2.00',length:'1.00'},volume:'6.28',unitWeight:'142.24',totalWeight:'284.48',pricingEnabled:false}}
 else if(p==='/metal/product/calculation-preview')body.data={volume:'6.28',weight:req.postDataJSON().metalTypeId==='3'?null:'142.24'}
 else if(p==='/metal/product'&&req.method()==='POST'){posts.push({path:p,data:req.postDataJSON()});body.id='9'}
 await route.fulfill({json:body})})
 await page.goto(path);return {posts,rules}
}
async function pick(page:Page,label:string,option:string){
 const field=page.getByRole('combobox',{name:new RegExp(label+'$')}).last()
 await expect(field).toBeEnabled()
 const choices=page.getByRole('option',{name:option,exact:true})
 await expect(async()=>{if(!await choices.isVisible())await field.press('ArrowDown');await expect(choices).toBeVisible({timeout:600})}).toPass({timeout:6000})
 await choices.click()
}
test('HALF_UP is exact, keeps null distinct, and never formats IDs as decimals',()=>{expect(roundDecimal('1.235')).toBe('1.24');expect(roundDecimal('-1.235')).toBe('-1.24');expect(roundDecimal('999999999999.995')).toBe('1000000000000.00');expect(roundDecimal('-0.004')).toBe('0.00');expect(decimalText(null)).toBe('—');expect(businessValue('33','referenceQuantity')).toBe('33');expect(businessValue('9007199254740993','id')).toBe('9007199254740993')})
for(const width of [1920,1440,768,390])test('rule cards and dialog fit at '+width,async({page})=>{
 await page.setViewportSize({width,height:1000});await setup(page);await expect(page.locator('.rule-card')).toHaveCount(1);await expect(page.locator('.el-table,.filter-row')).toHaveCount(0);await expect(page.getByLabel('密度（g/cm³）',{exact:true})).toHaveCount(0);
 const pi=page.getByLabel('π值',{exact:true}),factor=page.getByLabel('系数配置',{exact:true}),save=page.getByRole('button',{name:'保存参数',exact:true});await expect(page.getByRole('heading',{name:'本厂体积参数',exact:true})).toBeVisible();if(width>=768){const boxes=await Promise.all([pi.boundingBox(),factor.boundingBox(),save.boundingBox()]);expect(Math.max(...boxes.map(b=>b!.y))-Math.min(...boxes.map(b=>b!.y))).toBeLessThanOrEqual(1)}await expect(pi).toHaveValue('3.14');await expect(factor).toHaveValue('1.03');await expect(page.locator('.volume-config')).not.toContainText('已保存的体积与历史快照保持原值');await factor.fill('');await page.getByRole('button',{name:'保存参数',exact:true}).click();await expect(page.locator('.volume-config')).toContainText('请输入系数配置');if(width>=768){const boxes=await Promise.all([pi.boundingBox(),factor.boundingBox(),save.boundingBox()]);expect(Math.max(...boxes.map(b=>b!.y))-Math.min(...boxes.map(b=>b!.y))).toBeLessThanOrEqual(1)}expect(await page.locator('.volume-form').evaluate(e=>e.scrollWidth<=e.clientWidth+1)).toBeTruthy()
 await page.screenshot({path:'../.runtime/quote-rule-cards/cards-'+width+'.png',fullPage:true});await page.getByRole('button',{name:'增加报价',exact:true}).click();const dialog=page.getByRole('dialog',{name:'添加报价规则',exact:true});await expect(dialog).toBeVisible();await expect(dialog.getByLabel('密度（g/cm³）',{exact:true})).toBeFocused();await expect(dialog.getByLabel('密度（g/cm³）',{exact:true})).toHaveValue('');expect(await dialog.evaluate(e=>e.scrollWidth<=e.clientWidth+1)).toBeTruthy();await page.screenshot({path:'../.runtime/quote-rule-cards/dialog-'+width+'.png',fullPage:true})
})
test('rule save sends two decimal values and metal version',async({page})=>{const s=await setup(page);await page.getByRole('button',{name:'编辑',exact:true}).click();await page.getByRole('textbox',{name:'来料定制加工费',exact:true}).fill('22.655');await page.getByRole('button',{name:'保存配置',exact:true}).click();await expect.poll(()=>s.posts.length).toBe(1);expect(s.posts[0].data.materialPrice).toBe('22.66');expect(s.posts[0].data).not.toHaveProperty('density');expect(s.posts[0].data).toMatchObject({metalTypeId:'1',version:0,metalPrice:'4.00'});expect(s.posts[0].data).not.toHaveProperty('piValue');await expect(page.getByRole('dialog',{name:'编辑报价规则',exact:true})).not.toBeVisible();await expect(page.locator('.rule-card')).toContainText('22.66')})
test('adding metal in rule page selects it without inventing prices',async({page})=>{await setup(page);await page.getByRole('button',{name:'增加报价',exact:true}).click();await page.getByRole('button',{name:'添加金属类型',exact:true}).click();const d=page.getByRole('dialog',{name:'添加金属类型',exact:true});await d.getByLabel('金属名称',{exact:true}).fill('钌');await d.getByLabel('金属密度（g/cm³）').fill('21.46');await d.getByRole('button',{name:'保存',exact:true}).click();await expect(d).not.toBeVisible();await expect(page.getByLabel('密度（g/cm³）',{exact:true})).toHaveValue('21.46');await expect(page.getByRole('textbox',{name:'来料定制加工费',exact:true})).toHaveValue('');await expect(page.locator('.metal-type-control')).toContainText('钌')})
test('read-only rule account sees cards without write actions',async({page})=>{await setup(page,'/metal/quote-rule',['metal:quote-rule:list']);await expect(page.locator('.rule-card')).toBeVisible();for(const name of ['增加报价','编辑','删除','保存参数'])await expect(page.getByRole('button',{name,exact:true})).toHaveCount(0)})
test('quotation uses independent metal and shape with pricing inputs and no save action',async({page})=>{const s=await setup(page,'/metal/quotation');await pick(page,'加工类型','欠料定制');await page.getByLabel('理论损失重量（g）',{exact:true}).fill('0');await pick(page,'金属类型','铱');await pick(page,'产品类型','杆');await page.getByLabel('商品数量',{exact:true}).fill('2');await page.getByLabel('内径（cm）',{exact:true}).fill('0');await page.getByLabel('外径（cm）',{exact:true}).fill('2');await page.getByLabel(/长度（cm）$/).fill('1');await page.getByRole('button',{name:'开始计算',exact:true}).click();await expect(page.locator('.quote-results')).toContainText('284.48');expect(s.posts[0].data.items[0]).toMatchObject({metalTypeId:'1',productType:'杆',dimensions:{innerDiameter:'0.00',outerDiameter:'2.00',length:'1.00'}});await expect(page.getByRole('button',{name:'保存报价单',exact:true})).toHaveCount(0);expect(s.posts[0].data.items[0]).toMatchObject({processingType:'SHORTAGE_CUSTOM',lossWeight:'0.00'});await expect(page.locator('.quote-results')).toContainText('商品金额（元）')})
test('product can add and select unconfigured metal while retaining its draft',async({page})=>{const s=await setup(page,'/metal/product');await page.getByRole('button',{name:'添加',exact:true}).click();const d=page.getByRole('dialog',{name:'添加产品',exact:true});await pick(page,'所属产线','测试产线');await d.getByLabel(/产品编号$/).fill('PT1');await d.getByLabel(/产品名称$/).fill('测试杆');await d.getByRole('button',{name:'添加金属类型',exact:true}).click();const metal=page.getByRole('dialog',{name:'添加金属类型',exact:true});await metal.getByLabel('金属名称',{exact:true}).fill('钌');await metal.getByLabel('金属密度（g/cm³）').fill('21.46');await metal.getByRole('button',{name:'保存',exact:true}).click();await expect(metal).not.toBeVisible();await expect(d.getByLabel(/产品名称$/)).toHaveValue('测试杆');await d.getByRole('combobox',{name:/产品类型$/}).press('ArrowDown');await page.getByRole('option',{name:'杆',exact:true}).click();await d.getByLabel('内径（cm）',{exact:true}).fill('0');await d.getByLabel('外径（cm）',{exact:true}).fill('2');await d.getByLabel(/长度（cm）$/).fill('1');await d.getByRole('button',{name:'添加工序',exact:true}).click();await pick(page,'第1道加工工序','成型');await d.getByRole('button',{name:'确定',exact:true}).click();await expect.poll(()=>s.posts.some(p=>p.path==='/metal/product')).toBeTruthy();expect(s.posts.find(p=>p.path==='/metal/product').data).toMatchObject({metalTypeId:'3',productType:'杆',name:'测试杆',calculationVersion:2})})

test('decimal input displays two places without rewriting an untouched historical value',async({page})=>{
 await setup(page);
 await page.evaluate(async()=>{const vue=await import('/node_modules/.vite/deps/vue.js'),element=await import('/node_modules/.vite/deps/element-plus.js'),component=await import('/src/components/BusinessDecimalInput.vue');const host=document.createElement('div');host.id='legacy-decimal-test';document.body.append(host);const value=vue.ref('1.234567');(window as any).__legacyDecimal=value;vue.createApp({setup:()=>()=>vue.h(component.default,{modelValue:value.value,max:100,'onUpdate:modelValue':(v:string)=>value.value=v,inputmode:'decimal'})}).use(element.default).mount(host)});
 const input=page.locator('#legacy-decimal-test input');await expect(input).toHaveValue('1.23');await input.focus();await input.press('Tab');expect(await page.evaluate(()=>(window as any).__legacyDecimal.value)).toBe('1.234567');await input.fill('1.235');await input.press('Tab');await expect(input).toHaveValue('1.24');expect(await page.evaluate(()=>(window as any).__legacyDecimal.value)).toBe('1.24');for(const invalid of ['-0.004','100.000001','1.2345678']){await input.fill(invalid);await input.press('Tab');await expect(input).toHaveValue(invalid);expect(await page.evaluate(()=>(window as any).__legacyDecimal.value)).toBe(invalid)}
})

test('public parameters save independently of metal rules',async({page})=>{const s=await setup(page);await page.getByLabel('π值',{exact:true}).fill('3.145');await page.getByRole('button',{name:'保存参数',exact:true}).click();await expect.poll(()=>s.posts.length).toBe(1);expect(s.posts[0]).toMatchObject({path:'/metal/volume-rule',data:{piValue:'3.15',curvedBottomFactor:'1.03',version:0}});await page.getByRole('button',{name:'编辑',exact:true}).click();await expect(page.getByLabel('密度（g/cm³）',{exact:true})).toHaveValue('22.65');expect(s.posts.some(p=>p.path==='/metal/quote-rule')).toBe(false)})

test('shared save rounds curved factor together with pi',async({page})=>{const s=await setup(page);await page.getByLabel('系数配置',{exact:true}).fill('1.035');await page.getByRole('button',{name:'保存参数',exact:true}).click();await expect.poll(()=>s.posts.length).toBe(1);expect(s.posts[0]).toMatchObject({path:'/metal/volume-rule',data:{piValue:'3.14',curvedBottomFactor:'1.04',version:0}})})
test('shared save rejects a factor rounded to zero',async({page})=>{const s=await setup(page);await page.getByLabel('系数配置',{exact:true}).fill('0.004');await page.getByRole('button',{name:'保存参数',exact:true}).click();await expect(page.locator('.volume-config')).toContainText('系数配置须大于0');expect(s.posts).toHaveLength(0)})

for(const width of [1440,390])test('editing a metal rule opens a focused dialog at '+width,async({page})=>{
 await page.setViewportSize({width,height:650});const s=await setup(page);await page.getByRole('button',{name:'编辑',exact:true}).click();const dialog=page.getByRole('dialog',{name:'编辑报价规则',exact:true}),density=dialog.getByLabel('密度（g/cm³）',{exact:true});await expect(density).toBeFocused();await expect(density).toBeInViewport();await expect(density).toHaveValue('22.65');await expect(dialog.getByRole('combobox',{name:'金属类型',exact:true})).toBeDisabled();await dialog.getByRole('textbox',{name:'来料定制加工费',exact:true}).fill('20');await dialog.getByRole('button',{name:'取消',exact:true}).click();await expect(dialog).not.toBeVisible();await page.getByRole('button',{name:'编辑',exact:true}).click();await expect(density).toHaveValue('22.65');expect(s.posts).toHaveLength(0)
})
test('add rule saves a new card and cancel discards its draft',async({page})=>{
 const s=await setup(page);await page.getByRole('button',{name:'增加报价',exact:true}).click();const dialog=page.getByRole('dialog',{name:'添加报价规则',exact:true});await expect(dialog.getByLabel('密度（g/cm³）',{exact:true})).toBeFocused();await pick(page,'金属类型','铂');for(const[label,value]of [['来料定制加工费','0'],['欠料定制加工费','3'],['金属单价（元/g）','4']])await dialog.getByRole('textbox',{name:label,exact:true}).fill(value);await dialog.getByRole('button',{name:'保存配置',exact:true}).click();await expect(dialog).not.toBeVisible();await expect(page.locator('.rule-card')).toHaveCount(2);await expect(page.getByRole('article',{name:'铂报价规则',exact:true})).toContainText('21.46');expect(s.posts[0].data).toMatchObject({metalTypeId:'2',materialPrice:'0.00'});
 await page.getByRole('button',{name:'增加报价',exact:true}).click();await dialog.getByRole('button',{name:'取消',exact:true}).click();expect(s.posts).toHaveLength(1)
})
test('delete rule requires confirmation and hides only its card',async({page})=>{
 const s=await setup(page);await page.locator('.rule-card').getByRole('button',{name:'删除',exact:true}).click();let confirm=page.getByRole('dialog',{name:'删除报价规则',exact:true});await expect(confirm).toContainText('金属目录、产品及历史快照将保留');await confirm.getByRole('button',{name:'取消',exact:true}).click();await expect(confirm).not.toBeVisible();expect(s.posts).toHaveLength(0);await page.locator('.rule-card').getByRole('button',{name:'删除',exact:true}).click();await confirm.getByRole('button',{name:'删除',exact:true}).click();await expect(page.locator('.rule-card')).toHaveCount(0);expect(s.posts).toEqual([{path:'/metal/quote-rule/1',data:{version:0}}]);await page.getByRole('button',{name:'增加报价',exact:true}).click();await page.getByRole('combobox',{name:'金属类型',exact:true}).click();await expect(page.getByRole('option',{name:'铱',exact:true})).toBeVisible()
})
test('failed rule save keeps dialog and values for retry',async({page})=>{
 await setup(page);await page.route('**/dev-api/metal/quote-rule',route=>route.fulfill({json:{code:409,msg:'配置已被修改，请刷新后重试'}}));await page.getByRole('button',{name:'编辑',exact:true}).click();const dialog=page.getByRole('dialog',{name:'编辑报价规则',exact:true});await dialog.getByRole('textbox',{name:'来料定制加工费',exact:true}).fill('23');await dialog.getByRole('button',{name:'保存配置',exact:true}).click();await expect(page.getByText('配置已被修改，请刷新后重试',{exact:true})).toBeVisible();await expect(dialog).toBeVisible();await expect(dialog.getByRole('textbox',{name:'来料定制加工费',exact:true})).toHaveValue('23.00')
})

async function changeDialogDensity(page:Page,parent:Locator,value:string){
 await parent.getByRole('button',{name:'添加金属类型',exact:true}).click()
 const modal=page.getByRole('dialog',{name:'添加金属类型',exact:true})
 await modal.getByRole('row').filter({hasText:'铱'}).getByRole('button',{name:'改密度'}).click()
 await modal.getByLabel('金属密度（g/cm³）').fill(value)
 await modal.getByRole('button',{name:'保存',exact:true}).click()
 await expect(modal).toBeHidden()
}

for(const change of ['price','unit','density'])test('规则草稿与并发修改 '+change,async({page})=>{
 const {rules,posts}=await setup(page)
 await page.getByRole('button',{name:'增加报价'}).click()
 const d=page.getByRole('dialog',{name:'添加报价规则',exact:true}),price=d.getByRole('textbox',{name:'来料定制加工费',exact:true}),save=d.getByRole('button',{name:'保存配置'})
 await expect(d.getByLabel('密度（g/cm³）',{exact:true})).toBeFocused();await pick(page,'金属类型','铱');await price.fill('17');await price.press('Tab')
 // Simulate a second user's committed change before refreshing the metal inside the draft.
 if(change==='price')Object.assign(rules[0],{materialPrice:'8.00',version:1})
 if(change==='unit')Object.assign(rules[0],{materialFeeUnit:'PIECE',version:1})
 await changeDialogDensity(page,d,'21');await expect(price).toHaveValue('17.00')
 if(change==='density'){
  await save.click();await expect(d).toBeHidden()
  expect(posts.at(-1)?.data).toMatchObject({materialPrice:'17.00',version:1})
 }else{
  await expect(save).toBeDisabled()
  await d.getByRole('button',{name:'重新加载当前规则'}).click()
  await expect(save).toBeEnabled();await expect(price).toHaveValue(rules[0].materialPrice)
  await expect(d.getByRole('radiogroup',{name:'来料定制加工费单位'}).getByRole('radio',{name:change==='unit'?'元/件':'元/g',exact:true})).toBeChecked()
 }
})

for(const external of [false,true])test('物料草稿密度同步 '+(external?'外部冲突':'弹窗保存'),async({page})=>{
 const {rules,posts}=await setup(page,'/metal/material')
 await page.getByRole('button',{name:'添加',exact:true}).click()
 const d=page.getByRole('dialog',{name:'添加物料',exact:true}),density=d.getByLabel('金属密度（g/cm³）',{exact:true}),submit=d.getByRole('button',{name:'确定',exact:true})
 await d.getByLabel('物料名称',{exact:true}).fill('保留草稿');await pick(page,'金属类型','铱')
 const code=d.getByRole('textbox',{name:/编号|编码/});if(await code.count()&&await code.isEditable())await code.fill('MAT1');await pick(page,'材料形态','粉状')
 await density.fill('20')
 if(external){
  Object.assign(rules[0],{density:'21.00',version:1})
  await submit.click()
  await expect(d.getByRole('button',{name:'重新加载金属密度'})).toBeVisible()
  expect(posts.at(-1)?.data).toMatchObject({density:'20.00',densityVersion:0})
  await d.getByRole('button',{name:'重新加载金属密度'}).click()
 }else await changeDialogDensity(page,d,'21')
 await expect(density).toHaveValue('21.00')
 await expect(d.getByLabel('物料名称',{exact:true})).toHaveValue('保留草稿')
 await submit.click();await expect(d).toBeHidden()
 const data=posts.at(-1)?.data
 expect(data.name).toBe('保留草稿');expect(data).not.toHaveProperty('density');expect(data).not.toHaveProperty('densityVersion')
})
