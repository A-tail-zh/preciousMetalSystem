import {readFileSync,writeFileSync,existsSync} from 'node:fs'
import {join} from 'node:path'
import {test,expect,type Page} from './helpers/isolated-live-test'
import {login,api,ok} from '../../tools/local-test-client.mjs'

const scoped:Record<string,[string,string]> = {
  product:['产品编号','PERF_P_42'], 'production-line':['产线编号','PERF_L_42'],
  material:['物料编码','PERF_M_42'], process:['工序名称','Perf_Process_42']
}
const filters:Record<string,[string,string]> = {...scoped,factory:['工厂名称','Perf_F_00042']}
const retired = ['warehouse','work-order','warehouse-order','inventory']
const out = process.env.TEST_BULK_ARTIFACT_DIR
function manifest(){
  if(!out)throw Error('请先在 TEST_BULK_ARTIFACT_DIR 中生成种子清单')
  return JSON.parse(readFileSync(join(out,'expected.json'),'utf8'))
}
function record(key:string,fields:Record<string,unknown>){
  const file=join(out!,'performance.json')
  const data=existsSync(file)?JSON.parse(readFileSync(file,'utf8')):{}
  data[key]={...data[key],...fields}
  writeFileSync(file,JSON.stringify(data,null,2))
}
async function measure(key:string,path:string,token:string,check:(response:any)=>void){
  const samples:number[]=[]
  record(key,{samplesMs:[],apiErrors:[],medianMs:null,maxMs:null,firstScreenMs:null,firstScreenFailureMs:null,nextPageMs:null})
  const errors:{sample:number,code:number}[]=[]
  for(let i=0;i<5;i++){
    const start=performance.now()
    const response=await api(path,token)
    samples.push(Number((performance.now()-start).toFixed(2)))
    if(response.code!==200)errors.push({sample:i+1,code:response.code})
    record(key,{samplesMs:samples,apiErrors:errors})
    expect.soft(response.code,key+' API 业务响应码').toBe(200)
    if(response.code===200)check(response)
  }
  const sorted=[...samples].sort((a,b)=>a-b)
  record(key,{samplesMs:samples,medianMs:sorted[2],maxMs:sorted[4]})
  expect.soft(sorted[4],key+' API 最大耗时').toBeLessThan(5000)
}
function renderMetric(key:string,field:string,start:number,budget:number){
  const ms=Number((performance.now()-start).toFixed(2))
  record(key,{[field]:ms})
  expect.soft(ms,field).toBeLessThan(budget)
}
async function chooseFactory(page:Page,name:string){
  const picker=page.getByRole('search').getByRole('combobox',{name:'所属工厂',exact:true})
  await picker.fill(name)
  await page.getByRole('option',{name,exact:true}).click()
}

for(const key of ['factory',...Object.keys(scoped),'warning-record',...retired]){
 test('独立库分页 '+key,async({page,context,baseURL})=>{
  test.skip(retired.includes(key),'已确认停用的旧仓储与工单接口，单列历史验收')
  test.setTimeout(20*60_000)
  page.setDefaultTimeout(30000)
  const {pages,factoryId,factoryName}=manifest(),token=await login()
  const list='/metal/'+key+'/list',hasScope=key in scoped
  const match=(url:string)=>{const u=new URL(url);return u.pathname.endsWith(list)&&(!hasScope||u.searchParams.get('factoryId')===factoryId)}
  try{
   await measure(key,list+'?pageNum=1&pageSize=16'+(hasScope?'&factoryId='+factoryId:''),token,r=>expect(r.total).toBe(pages[key]))
   await context.addCookies([{name:'Admin-Token',value:token,url:baseURL!}])
   const firstStart=performance.now()
   const first=page.waitForRequest(r=>match(r.url()),{timeout:30000})
   await page.goto('/metal/'+key)
   if(hasScope)await chooseFactory(page,factoryName)
   const firstRequest=await first,firstResponse=await firstRequest.response()
   if(!firstResponse){
    record(key,{firstScreenFailureMs:Number((performance.now()-firstStart).toFixed(2))})
    throw Error('首屏请求失败：'+firstRequest.failure()?.errorText)
   }
   const a=ok(await firstResponse.json())
   expect(a.total).toBe(pages[key]);expect(a.rows).toHaveLength(16)
   const rows=page.locator('.el-table__body .el-table__row')
   await expect(rows).toHaveCount(16)
   renderMetric(key,'firstScreenMs',firstStart,30000)
   await page.screenshot({path:join(out!,key+'-first.png')})
   const next=page.waitForResponse(r=>match(r.url())&&new URL(r.url()).searchParams.get('pageNum')==='2')
   const nextStart=performance.now()
   await page.locator('.el-pagination .btn-next').click()
   const b=ok(await(await next).json())
   expect(b.rows).toHaveLength(16)
   const id=(row:any)=>String(row.id??row.factoryId)
   expect(b.rows.every((row:any)=>!a.rows.some((previous:any)=>id(previous)===id(row)))).toBe(true)
   await expect(page.locator('.el-pager .is-active')).toHaveText('2')
   await expect(rows).toHaveCount(16)
   await expect(page.locator('.el-loading-mask:visible')).toHaveCount(0)
   renderMetric(key,'nextPageMs',nextStart,10000)
   await page.screenshot({path:join(out!,key+'.png')})
   if(key in filters){
    const [label,value]=filters[key]
    const control=page.getByPlaceholder(label,{exact:true})
    await control.fill(value)
    const queried=page.waitForResponse(r=>match(r.url())&&new URL(r.url()).searchParams.get('pageNum')==='1')
    await page.getByRole('button',{name:'查询',exact:true}).click()
    const filtered=ok(await(await queried).json())
    expect(filtered.total).toBeGreaterThan(0);expect(filtered.total).toBeLessThan(a.total)
    await expect(page.locator('.el-pager .is-active')).toHaveText('1')
    const restored=page.waitForResponse(r=>match(r.url()))
    await page.getByRole('button',{name:'重置',exact:true}).click()
    if(hasScope){await expect(page.getByRole('button',{name:'查询',exact:true})).toBeDisabled();await chooseFactory(page,factoryName)}
    expect(ok(await(await restored).json()).total).toBe(a.total)
    await expect(control).toHaveValue('')
   }
  }finally{await api('/logout',token,'POST')}
 })
}

test('独立库看板使用种子清单统计',async({page,context,baseURL})=>{
 test.setTimeout(90000)
 const {dashboardWorkOrders}=manifest(),token=await login()
 try{
  await measure('dashboard','/metal/dashboard',token,r=>expect(r.data.workOrders.total).toBe(dashboardWorkOrders))
  await context.addCookies([{name:'Admin-Token',value:token,url:baseURL!}])
  const loaded=page.waitForResponse(r=>/\/metal\/dashboard(?:\?|$)/.test(r.url()))
  const start=performance.now()
  await page.goto('/index')
  expect(ok(await(await loaded).json()).data.workOrders.total).toBe(dashboardWorkOrders)
  const card=page.locator('.summary-card').first()
  await expect(card).toContainText(dashboardWorkOrders+'单')
  renderMetric('dashboard','firstScreenMs',start,30000)
  const choice=page.getByRole('combobox',{name:'看板工厂',exact:true})
  await choice.click()
  await expect(page.getByRole('option').first()).toBeVisible()
  expect(await page.getByRole('option').count()).toBeLessThan(100)
  await choice.fill('Perf_F_09999')
  const scopedResult=page.waitForResponse(r=>r.url().includes('/metal/dashboard?factoryId='))
  await page.getByRole('option',{name:'Perf_F_09999',exact:true}).click()
  expect(ok(await(await scopedResult).json()).data.workOrders.total).toBe(0)
  await expect(card).toContainText('0单')
 }finally{await api('/logout',token,'POST')}
})
