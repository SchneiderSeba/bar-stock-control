import {supportHeaders,bindIdentity,clearIdentity} from './companyScope'
import {isTestWorkspace,workspaceAsset} from './testWorkspace'
import type {InvoiceHeader,InvoiceLineSummary,InvoiceProductOption,ListPage,ProductPurchase,ProductSummary,StockMovementPage,StockReconciliation,SalesReport,ProductMixPreview,CsvPreview,MenuRecipe,DashboardData,Invoice,Product,Supplier,User,TipEmployee,TipPeriod,TipPeriodSummary,ShiftEntry,LaborEmployee,LaborTarget,CreatedLaborEmployee} from './types'
export class ApiError extends Error {
 constructor(message:string, readonly status:number){super(message)}
}
export async function request<T>(path:string,options:RequestInit={}):Promise<T>{
 const headers=new Headers(options.headers)
 supportHeaders(headers,path)
 if(isTestWorkspace() && !path.startsWith('/auth/') && !path.startsWith('/master/') && path!=='/admin/test-data') headers.set('X-BarStock-Workspace','demo')
 if(options.body && !(options.body instanceof FormData)) headers.set('Content-Type','application/json')
 if(options.method && !['GET','HEAD'].includes(options.method)){
  const response=await fetch('/api/auth/csrf',{credentials:'same-origin'})
  if(!response.ok) throw new Error('No se pudo preparar el formulario. Intenta de nuevo.')
  const csrf=await response.json();headers.set(csrf.headerName,csrf.token)
 }
 const response=await fetch(`/api${path}`,{...options,headers,credentials:'same-origin'})
 if(!response.ok){
  if(response.status===401 && (!path.startsWith('/auth/')||path==='/auth/password')) window.dispatchEvent(new Event('session-expired'))
  const error=await response.json().catch(()=>({}))
  throw new ApiError(error.message || (response.status===400?'Revisa los datos del formulario.':response.status===413?'La imagen debe pesar como máximo 2 MB.':'No se pudo completar la operación.'), response.status)
 }
 return response.json()
}
const post=(body:unknown):RequestInit=>({method:'POST',body:JSON.stringify(body)})
export const auth={config:()=>request<{multiTenant:boolean}>('/auth/config'),me:()=>request<User>('/auth/me').then(bindIdentity),login:(email:string,password:string)=>request<User>('/auth/login',post({email,password})).then(bindIdentity),register:(name:string,email:string,password:string)=>request<User>('/auth/register',post({name,email,password})).then(bindIdentity),logout:()=>request('/auth/logout',{method:'POST'}).then(x=>{clearIdentity();return x}),password:(currentPassword:string,newPassword:string)=>request('/auth/password',post({currentPassword,newPassword})),users:()=>request<User[]>('/admin/users')}
export const api={productSummaries:()=>request<ProductSummary[]>('/products/summary'),salesReports:()=>request<SalesReport[]>('/sales-reports'),uploadSalesReport:(body:FormData)=>request<SalesReport>('/sales-reports',{method:'POST',body}),previewSalesCsv:(body:FormData)=>request<CsvPreview>('/sales-reports/csv/preview',{method:'POST',body}),previewProductMix:(body:FormData)=>request<ProductMixPreview>('/sales-reports/product-mix/preview',{method:'POST',body}),uploadProductMix:(body:FormData)=>request<SalesReport>('/sales-reports/product-mix',{method:'POST',body}),applySalesReport:(id:number)=>request<SalesReport>(`/sales-reports/${id}/apply`,{method:'POST'}),recipes:()=>request<MenuRecipe[]>('/recipes'),createRecipe:(body:unknown)=>request<MenuRecipe>('/recipes',post(body)),updateRecipe:(id:number,body:unknown)=>request<MenuRecipe>(`/recipes/${id}`,{method:'PUT',body:JSON.stringify(body)}),dashboard:()=>request<DashboardData>('/dashboard'),products:()=>request<Product[]>('/products'),suppliers:()=>request<Supplier[]>('/suppliers'),invoices:()=>request<Invoice[]>('/invoices'),createProduct:(body:unknown)=>request<Product>('/products',post(body)),createProductsBulk:(body:unknown)=>request<Product[]>('/products/bulk',post(body)),updateProduct:(id:number,body:unknown)=>request<Product>(`/products/${id}`,{method:'PUT',body:JSON.stringify(body)}),uploadImage:(id:number,file:File)=>{const body=new FormData();body.append('file',file);return request<Product>(`/products/${id}/image`,{method:'POST',body})},deleteImage:(id:number)=>request<Product>(`/products/${id}/image`,{method:'DELETE'}),createSupplier:(body:unknown)=>request<Supplier>('/suppliers',post(body)),updateSupplier:(id:number,body:unknown)=>request<Supplier>(`/suppliers/${id}`,{method:'PUT',body:JSON.stringify(body)}),createInvoice:(body:unknown)=>request<Invoice>('/invoices',post(body)),adjustStock:(id:number,body:unknown)=>request<{requestId:string;movementId:number}>(`/products/${id}/adjust/idempotent`,post(body))}
export const inventoryRead={
 productMovements:(id:number,after:string|null,signal:AbortSignal)=>request<StockMovementPage>(
  `/products/${id}/movements/page`+(after===null?'':'?'+new URLSearchParams({after})),{signal}),
 stockReconciliation:(id:number,signal:AbortSignal)=>request<StockReconciliation>(`/products/${id}/reconciliation`,{signal}),
 productPage:(page:number,q:string,signal:AbortSignal)=>request<ListPage<ProductSummary>>('/products/page?'+new URLSearchParams({page:String(page),q}),{signal}),
 product:(id:number,signal?:AbortSignal)=>request<Product>(`/products/${id}`,{signal}),
 productPurchases:(id:number,signal:AbortSignal)=>request<ProductPurchase[]>(`/products/${id}/purchases`,{signal}),
 invoicePage:(page:number,filter:string,signal:AbortSignal)=>{const query=new URLSearchParams(filter);query.set('page',String(page));return request<ListPage<InvoiceHeader>>('/invoices/page?'+query,{signal})},
 registerInvoicePayment:(id:number,body:{paymentDate:string;expectedTotal:number;reference:string;confirmed:boolean})=>request<{id:number}>(`/invoices/${id}/payment`,post(body)),
 invoiceLines:(id:number,signal:AbortSignal)=>request<InvoiceLineSummary[]>(`/invoices/${id}/lines`,{signal}),
 invoiceProducts:(supplier:number,signal:AbortSignal)=>request<InvoiceProductOption[]>(`/suppliers/${supplier}/invoice-products`,{signal}),
}
export const productImage=(product:Pick<Product,'id'|'imageVersion'>)=>workspaceAsset(`/api/products/${product.id}/image?v=${product.imageVersion}`)
export const salesReportFile=(id:number)=>workspaceAsset(`/api/sales-reports/${id}/file`)
export const testDataApi={status:()=>request<{generated:boolean}>('/admin/test-data'),generate:()=>request<{generated:boolean}>('/admin/test-data',{method:'POST'}),clear:()=>request<{generated:boolean}>('/admin/test-data',{method:'DELETE'})}
export const tipsApi={employees:()=>request<TipEmployee[]>('/tips/employees'),createEmployee:(body:unknown)=>request<TipEmployee>('/tips/employees',post(body)),updateEmployee:(id:number,body:unknown)=>request<TipEmployee>(`/tips/employees/${id}`,{method:'PUT',body:JSON.stringify(body)}),periods:()=>request<TipPeriod[]>('/tips/periods'),periodSummaries:()=>request<TipPeriodSummary[]>('/tips/periods/summary'),period:(id:number)=>request<TipPeriod>(`/tips/periods/${id}`),createPeriod:(startDate:string)=>request<TipPeriod>('/tips/periods',post({startDate})),setDay:(id:number,day:string,cash:number)=>request<TipPeriod>(`/tips/periods/${id}/days`,{method:'PUT',body:JSON.stringify({day,cash})}),setHours:(id:number,day:string,employeeId:number,hours:number)=>request<TipPeriod>(`/tips/periods/${id}/hours`,{method:'PUT',body:JSON.stringify({day,employeeId,hours})}),confirm:(id:number)=>request<TipPeriod>(`/tips/periods/${id}/confirm`,{method:'POST'}),pay:(id:number)=>request<TipPeriod>(`/tips/periods/${id}/pay`,{method:'POST'})}
export const generalApi={shifts:(startDate:string,endDate:string)=>request<ShiftEntry[]>(`/general/shifts?startDate=${startDate}&endDate=${endDate}`),saveShift:(body:unknown)=>request<ShiftEntry>('/general/shifts',{method:'PUT',body:JSON.stringify(body)}),importTipShifts:(periodId:number)=>request<TipPeriod>(`/tips/periods/${periodId}/import-shifts`,{method:'POST'}),employeePositions:()=>request<string[]>('/general/employees/positions'),employees:()=>request<LaborEmployee[]>('/general/employees'),employee:(id:number)=>request<LaborEmployee>(`/general/employees/${id}`),createEmployee:(body:unknown)=>request<CreatedLaborEmployee>('/general/employees',post(body)),updateEmployee:(id:number,body:unknown)=>request<LaborEmployee>(`/general/employees/${id}`,{method:'PUT',body:JSON.stringify(body)}),targets:(startDate:string,endDate:string)=>request<LaborTarget[]>(`/general/labor-targets?startDate=${startDate}&endDate=${endDate}`),saveTarget:(body:unknown)=>request<LaborTarget>('/general/labor-targets',{method:'PUT',body:JSON.stringify(body)})}

export type BarLocation={id:number;name:string;address:string}
export const locationsApi={
 list:()=>request<BarLocation[]>('/locations'),
 create:(body:unknown)=>request<BarLocation>('/locations',post(body)),
 update:(id:number,body:unknown)=>request<BarLocation>('/locations/'+id,{method:'PUT',body:JSON.stringify(body)}),
}
export type DeliveryStatus='ACCEPTED'|'DELIVERED'|'BOUNCED'|'DELAYED'|'FAILED'|'SUPPRESSED'|'COMPLAINED'|'ACTIVITY'|'UNKNOWN'
export type PurchaseStatus='DRAFT'|'SENDING'|'SENT'|'UNCERTAIN'
export type PurchaseLine={productId:number;sku:string;name:string;quantity:number;unit:string;unitPrice:number|null;total:number|null}
export type PurchaseSnapshot={number:string;supplierId:number;supplierName:string;recipient:string;deliveryDate:string;customerName:string;customerNumber:string;deliveryAddress:string;phone:string;replyTo:string;comment:string;lines:PurchaseLine[];total:number|null;locationId?:number|null}
export type PurchaseDetails={id:string;createdAt:string;createdBy:string;status:PurchaseStatus;sendStartedAt:string|null;sentAt:string|null;sentBy:string|null;order:PurchaseSnapshot;subject:string;disabledReason:string|null;sendErrorCode?:string|null;providerMessageId?:string|null;deliveryStatus?:DeliveryStatus|null;deliveryCheckedAt?:string|null;deliveryAttemptedAt?:string|null;deliveryErrorCode?:string|null;deliveryReconciledAt?:string|null;deliveryReconciledBy?:string|null;deliveryLookupAllowed?:boolean;destinationChangedReason?:string|null}
export type PurchaseSummary={id:string;number:string;createdAt:string;createdBy:string;supplierName:string;deliveryDate:string;status:PurchaseStatus;total:number|null;customerName:string;locationId?:number|null;deliveryStatus?:DeliveryStatus|null}
export type PurchaseInput={requestId:string;supplierId:number;locationId:number;deliveryDate:string;customerNumber:string;phone:string;replyTo:string;comment:string;items:{productId:number;supplierSku:string;quantity:number}[]}
export const purchaseOrdersApi={
 businessDate:(signal?:AbortSignal)=>request<{today:string;millisecondsUntilNextDay:number}>('/purchase-orders/business-date',{signal,cache:'no-store'}),
 settings:()=>request<{today:string;disabledReason:string|null;defaultReplyTo?:string}>('/purchase-orders/settings'),
 list:(page:number)=>request<{items:PurchaseSummary[];hasNext:boolean}>('/purchase-orders?page='+page),
 catalog:(id:number,signal:AbortSignal)=>request<InvoiceProductOption[]>('/purchase-orders/catalog/'+id,{signal}),
 create:(input:PurchaseInput)=>request<PurchaseDetails>('/purchase-orders',post(input)),
 get:(id:string)=>request<PurchaseDetails>('/purchase-orders/'+id,{cache:'no-store'}),
 deliveryStatus:(id:string,messageId?:string)=>request<PurchaseDetails>('/purchase-orders/'+id+'/delivery-status',post({messageId})),
 send:(id:string,expectedRecipient:string)=>request<PurchaseDetails>('/purchase-orders/'+id+'/send',post({confirmed:true,expectedRecipient})),
 document:(id:string,format:'pdf'|'csv')=>workspaceAsset('/api/purchase-orders/'+id+'/documents/'+format),
}
