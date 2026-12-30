import {test,expect,type Page,type BrowserContext} from './isolated-live-test'
import {workOrderFixture} from '../../../tools/work-order-test-fixture.mjs'
import {api,ok,detail,sql,login} from '../../../tools/local-test-client.mjs'
import {fillLiveQuote} from './live-quotation'
import {execFileSync} from 'node:child_process'
import {createHash} from 'node:crypto'
import {readFileSync} from 'node:fs'

export async function verifyLiveQuotationDownload(page:Page,context:BrowserContext,shape:string,dimensions:Record<string,string>){
 const f=await workOrderFixture()
 try{
  await context.addCookies([{name:'Admin-Token',value:f.admin,url:String(test.info().project.use.baseURL)}]);await page.goto('/metal/quotation')
  await fillLiveQuote(page,f.prefix+'厂A',shape,dimensions)
  const saving=page.waitForResponse(r=>r.url().endsWith('/metal/quotation/save')&&r.request().method()==='POST')
  await page.getByRole('button',{name:'开始计算',exact:true}).click();const saved=ok(await(await saving).json()).data
  await expect(page.locator('.quote-results')).toContainText(saved.quoteNo)
  await expect(page.locator('.quote-results .el-image img')).toBeVisible()
  for(const [key,value] of Object.entries(dimensions))expect(saved.items[0].dimensions[key]).toBe(Number(value).toFixed(2))
  const image=await fetch(process.env.TEST_API_BASE_URL+`/metal/quotation/orders/${saved.id}/items/1/image?factoryId=${f.factoryA}`,{headers:{Authorization:'Bearer '+f.admin}})
  expect(image.status).toBe(200);const hash=createHash('sha256').update(Buffer.from(await image.arrayBuffer())).digest('hex')
  expect(hash).toMatch(/^[a-f0-9]{64}$/)
  const rule=ok(await api('/metal/quote-rule?metalTypeId='+f.metalA+'&factoryId='+f.factoryA,f.admin)).data
  ok(await api('/metal/quote-rule',f.admin,'PUT',{...rule,density:'25.00',lossPrice:'99.00'}))
  const frozen=ok(await api('/metal/quotation/orders/'+saved.id+'?factoryId='+f.factoryA,f.admin)).data
  expect(frozen.items).toEqual(saved.items);expect(frozen.totalPrice).toBe(saved.totalPrice)
  const [download]=await Promise.all([page.waitForEvent('download'),page.locator('.quote-results').getByRole('button',{name:'下载报价单',exact:true}).click()])
  expect(download.suggestedFilename()).toBe(saved.quoteNo+'.doc')
  const file=test.info().outputPath('quotation.doc');await download.saveAs(file)
  const text=execFileSync('python',['-c',`import re,sys
from pathlib import Path
html=Path(sys.argv[1]).read_text(encoding='utf-8')
print(re.sub(r'<[^>]+>','',html))
`,file],{encoding:'utf8'})
  expect(text).toContain(saved.quoteNo)
  expect(text).toContain('宝鸡铱钌金属材料有限公司')
  expect(text).toContain('铱'+shape)
  expect(text).toContain(String(saved.items[0].quantity))
  expect(text).toContain(Number(saved.totalPrice).toFixed(2))
  expect(text).toMatch(/30个工作日|生产周期/)
  expect(readFileSync(file,'utf8')).toContain('ProgId')
  const before=sql('SELECT COUNT(*) FROM metal_saved_quotation WHERE factory_id='+f.factoryA)
  await Promise.all([page.waitForEvent('download'),page.locator('.quote-results').getByRole('button',{name:'下载报价单',exact:true}).click()])
  expect(sql('SELECT COUNT(*) FROM metal_saved_quotation WHERE factory_id='+f.factoryA)).toBe(before)
  const menus=ok(await api('/metal/options/menus',f.admin)).data.filter((m:any)=>m.perms==='metal:quotation:list')
  const role=await detail('/system/role',f.roleB,f.admin)
  ok(await api('/system/role',f.admin,'PUT',{...role,menuIds:[...new Set([...role.menuIds,...menus.map((m:any)=>m.id)])]}))
  const other=await login(f.phoneB,f.password)
  try{expect((await api('/metal/quotation/orders/'+saved.id+'/download?factoryId='+f.factoryB,other)).code).toBe(403)}finally{await api('/logout',other,'POST')}
 }finally{await f.cleanup()}
}
