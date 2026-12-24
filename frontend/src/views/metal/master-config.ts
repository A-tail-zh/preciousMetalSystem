import {roundDecimal,exactDecimalText} from '@/utils/business-decimal'
export type MasterKind = 'line' | 'product' | 'material' | 'process' | 'staff' | 'role'
export interface ProductDimension {key:string;label:string;unit?:string;allowZero?:boolean}
const dimensionLabels:Record<string,string> = {
 innerDiameter:"内径",
 outerDiameter:"外径",
 wallThickness:"壁厚",
 innerHeight:"内高",
 bottomThickness:"底厚",
 upperInnerDiameter:"上内径",
 upperWallThickness:"上壁厚",
 upperOuterDiameter:"上外径",
 upperInnerHeight:"上内高",
 lowerInnerDiameter:"下内径",
 lowerInnerHeight:"下内高",
 lowerWallThickness:"下壁厚",
 angle:"夹角",
 straightHeight:"内直壁高",
 height:"全高",
 rHeight:"内弧深度（R的高度）",
 innerLength:"内长",
 innerWidth:"内宽",
 coldDiameter:"冷端直径",
 coldLength:"冷端长度",
 middleDiameter:"中端直径",
 middleLength:"中端长度",
 hotDiameter:"热端直径",
 hotLength:"热端长度",
 length:"长度",
 width:"宽",
 thickness:"厚度",
 diameter:"直径",
 volume:"体积"
}
const fields=(...keys:string[]):ProductDimension[]=>keys.map(key=>({key,label:dimensionLabels[key],unit:key==='angle'?'°':key==='volume'?'cm³':'cm',allowZero:key==='angle'}))
export const productDimensions:Record<string,ProductDimension[]>={
 "平底坩埚":fields("innerDiameter", "wallThickness", "outerDiameter", "innerHeight", "bottomThickness"),
 "梯形坩埚":fields("upperInnerDiameter", "upperWallThickness", "upperOuterDiameter", "upperInnerHeight", "lowerInnerDiameter", "lowerInnerHeight", "lowerWallThickness", "bottomThickness", "angle"),
 "弧底坩埚":fields("innerDiameter", "wallThickness", "outerDiameter", "straightHeight", "height", "rHeight").map(f=>f.key==="height"?{...f,label:"全高（外部）"}:f),
 "方形坩埚":fields("bottomThickness", "wallThickness", "innerLength", "innerWidth", "innerHeight"),
 "实心杆":fields("coldDiameter", "coldLength", "middleDiameter", "middleLength", "hotDiameter", "hotLength"),
 "空心管":fields("innerDiameter", "wallThickness", "outerDiameter", "length"),
 "圆形靶材":fields("diameter", "thickness"),
 "方形靶材/方形盖":fields("length", "width", "thickness"),
 "环形靶材/环":fields("innerDiameter", "wallThickness", "outerDiameter", "thickness"),
 "销子":fields("diameter", "length"),
 "后热器/模具":fields("volume")
}
export const derivedDimension=(key:string)=>key==='outerDiameter'||key==='upperOuterDiameter'||key==='angle'
export function updateDerivedDimensions(d:Record<string,string>,productType?:string){
 if ('angle' in d) {
  const values=[d.upperInnerDiameter,d.lowerInnerDiameter,d.lowerInnerHeight]
  const [upper,lower,height]=values.map(v=>Number(roundDecimal(v)))
  d.angle=values.every(v=>/^\d{1,14}(\.\d{1,6})?$/.test(v))&&upper>=lower&&lower>0&&height>0
   ? (Math.atan2(upper-lower,2*height)*180/Math.PI).toFixed(2) : ''
 }
 for(const [outer,inner,wall] of [['outerDiameter','innerDiameter','wallThickness'],['upperOuterDiameter','upperInnerDiameter','upperWallThickness']]){
  if(!(outer in d))continue
  const a=d[inner],b=d[wall]
  const cents=(v:string)=>BigInt(roundDecimal(v).replace('.',''))
  if(![a,b].every(v=>/^\d{1,14}(\.\d{1,6})?$/.test(v))){d[outer]='';continue}
  if(productType==='环形靶材/环'){
   const micros=(v:string)=>{const [whole,fraction='']=v.split('.');return BigInt(whole+fraction.padEnd(6,'0'))}
   const total=micros(a)+2n*micros(b)
   d[outer]=exactDecimalText(String(total/1000000n)+'.'+String(total%1000000n).padStart(6,'0'))
   continue
  }
  const n=cents(a)+2n*cents(b)
  d[outer]=(n/100n)+'.'+String(n%100n).padStart(2,'0')
 }
}
export function productDimensionValues(product:{productType?:string;dimensions?:Record<string,string>}){
 const result=Object.fromEntries(productFields(product).map(d=>[d.key,product.dimensions?.[d.key]??'']))
 updateDerivedDimensions(result,product.productType)
 return result
}
export const productTypes=Object.keys(productDimensions)
export function productFields(product:{productType?:string;dimensions?:Record<string,string>}):ProductDimension[]{
 if(product.productType==='实心杆' && product.dimensions && 'diameter' in product.dimensions)return fields('diameter','length')
 return productDimensions[product.productType??'']??[]
}

export const processTypes = ['粉料', '旧锅清理', '碎料', '熔锭', '闸板', '线切割', '卷板成型', '焊接', '喷砂成品']

export interface Column {
    key: string;
    label: string;
    width: number
}

const cols = (items: [string, string, number][]): Column[] => items.map(([key, label, width]) => ({key, label, width}))
export const masterConfigs = {
    line: {
        title: '产线管理',
        endpoint: '/metal/production-line',
        permission: 'metal:production-line',
        width: 708,
        columns: cols([['code', '产线编号', 72], ['name', '产线名称', 72], ['factoryName','工厂名称',140], ['productNames', '产品名称', 128], ['creatorName', '创建人', 72], ['createTime', '创建时间', 128]])
    },
    product: {
        title: '产品管理',
        endpoint: '/metal/product',
        permission: 'metal:product',
        width: 990,
        columns: cols([['code', '产品编号', 70], ['name', '产品名称', 110], ['metalTypeName','金属类型',100], ['productType','产品类型',120], ['specification', '规格型号', 220], ['volume', '产品体积', 76], ['purity', '纯度', 56], ['weight', '理论成品净重（g）', 135], ['creatorName', '创建人', 64], ['createTime', '创建时间', 130]])
    },
    material: {
        title: '物料管理',
        endpoint: '/metal/material',
        permission: 'metal:material',
        width: 936,
        columns: cols([['code', '物料编码', 132], ['name', '物料名称', 220], ['metalTypeName', '金属类型', 120], ['materialForm', '材料形态', 110], ['specification', '规格型号', 136], ['creatorName', '创建人', 100], ['createTime', '创建时间', 140]])
    },
    process: {
        title: '工序管理',
        endpoint: '/metal/process',
        permission: 'metal:process',
        width: 990,
        columns: cols([['id', '工序ID', 98], ['name', '工序名称', 130],  ['description', '工序描述', 250], ['creatorName', '创建人', 130], ['updateTime', '更新时间', 146]])
    },
    staff: {
        title: '人员管理',
        endpoint: '/system/user',
        permission: 'system:user',
        width: 1032,
        columns: cols([['phonenumber', '手机号', 146], ['nickName', '姓名', 100], ['factoryName', '工厂名称', 160], ['roleNames', '角色', 180], ['creatorName','创建人',110], ['status', '状态', 66], ['createTime', '创建时间', 144]])
    },
    role: {
        title: '角色管理',
        endpoint: '/system/role',
        permission: 'system:role',
        width: 1004,
        columns: cols([['roleName', '角色名称', 210], ['factoryName', '所属工厂名称', 210], ['roleSort', '显示顺序', 130], ['status', '状态', 80], ['createTime', '创建时间', 190]])
    }
} satisfies Record<MasterKind, {
    title: string;
    endpoint: string;
    permission: string;
    width: number;
    columns: Column[]
}>
