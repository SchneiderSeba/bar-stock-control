import {useEffect,useState} from 'react'
import {Link,useParams} from 'react-router-dom'
import {api,inventoryRead,productImage} from './api'
import {ProductForm} from './Products'
import ProductLink from './ProductLink'
import {stockUnit,purchaseUnit,pricedQuantity} from './inventory'
import type {Product,Supplier,ProductPurchase,StockMovement,StockReconciliation} from './types'
const euro=new Intl.NumberFormat('en-IE',{style:'currency',currency:'EUR'})
const movementNames={PURCHASE:'Compra',SALE:'Venta',ADJUSTMENT:'Ajuste / consumo',WASTE:'Merma'}
export default function ProductDetails({suppliers,reload}:{suppliers:Supplier[];reload:()=>Promise<void>}){
 const {id}=useParams()
 return <ProductDetailsPanel key={id} id={Number(id)} suppliers={suppliers} reload={reload}/>
}
function ProductDetailsPanel({id,suppliers,reload}:{id:number;suppliers:Supplier[];reload:()=>Promise<void>}){
 const [editing,setEditing]=useState(false),[product,setProduct]=useState<Product>(),[purchases,setPurchases]=useState<ProductPurchase[]>([])
 const [movements,setMovements]=useState<StockMovement[]>([]),[loading,setLoading]=useState(true),[error,setError]=useState('')
 const [reconciliation,setReconciliation]=useState<StockReconciliation>(),[reconciliationError,setReconciliationError]=useState('')
 const [detailError,setDetailError]=useState(''),[revision,refresh]=useState(0)
 useEffect(()=>{
  if(!Number.isSafeInteger(id)||id<1){setLoading(false);setDetailError('Producto no encontrado.');return}
  const request=new AbortController()
  setLoading(true);setError('');setDetailError('');setReconciliation(undefined);setReconciliationError('')
  Promise.all([inventoryRead.product(id,request.signal),inventoryRead.productPurchases(id,request.signal)]).then(([item,history])=>{
   if(!request.signal.aborted){setProduct(item);setPurchases(history)}
  }).catch((cause:unknown)=>{
   if(!request.signal.aborted)setDetailError(cause instanceof Error?cause.message:'No se pudo cargar el detalle del producto.')
  })
  api.productMovements(id,request.signal).then(result=>{if(!request.signal.aborted)setMovements(result)})
   .catch((cause:unknown)=>{if(!request.signal.aborted)setError(cause instanceof Error?cause.message:'No se pudo cargar el historial de stock.')})
   .finally(()=>{if(!request.signal.aborted)setLoading(false)})
  inventoryRead.stockReconciliation(id,request.signal)
   .then(result=>{if(!request.signal.aborted)setReconciliation(result)})
   .catch(()=>{if(!request.signal.aborted)setReconciliationError('No se pudo consultar la conciliación de stock.')})
  return ()=>request.abort()
 },[id,revision])
 if(!product&&!detailError)return <article className="card" role="status">Cargando detalle del producto…</article>
 if(!product)return <article className="card"><h2>Detalle del producto</h2><p className="error" role="alert">{detailError}</p><div className="form-actions"><Link className="secondary" to="/products">Volver a Productos</Link><button className="primary" onClick={()=>refresh(v=>v+1)}>Reintentar</button></div></article>
 const p=product,quantity=pricedQuantity(p),margin=p.sellingPrice?(p.sellingPrice-p.costPrice)/p.sellingPrice*100:0
 const historicCosts=purchases.map(item=>Number(item.unitCost)),lowestCost=historicCosts.length?Math.min(...historicCosts):p.costPrice,highestCost=historicCosts.length?Math.max(...historicCosts):p.costPrice
 const purchasedUnits=purchases.reduce((sum,item)=>sum+Number(item.quantity),0),weightedCost=purchases.length&&purchasedUnits?purchases.reduce((sum,item)=>sum+Number(item.quantity)*Number(item.unitCost),0)/purchasedUnits:p.costPrice
 const historicMargin=p.sellingPrice?(p.sellingPrice-weightedCost)/p.sellingPrice*100:0,costChange=weightedCost?(p.costPrice-weightedCost)/weightedCost*100:0
 const supplierStats=Array.from(purchases.reduce((map,item)=>{const current=map.get(item.supplierId)??{id:item.supplierId,name:item.supplierName,quantity:0,total:0,lastDate:item.invoiceDate,lastCost:Number(item.unitCost)};current.quantity+=Number(item.quantity);current.total+=Number(item.lineTotal);if(item.invoiceDate>=current.lastDate){current.lastDate=item.invoiceDate;current.lastCost=Number(item.unitCost)};map.set(item.supplierId,current);return map},new Map<number,{id:number;name:string;quantity:number;total:number;lastDate:string;lastCost:number}>()).values()).map(entry=>({...entry,averageCost:entry.quantity?entry.total/entry.quantity:0})).sort((a,b)=>a.averageCost-b.averageCost)
 const bestSupplier=supplierStats[0]
 return <>{detailError&&<p className="error" role="alert">{detailError} <button className="secondary" onClick={()=>refresh(v=>v+1)}>Reintentar</button></p>}<div className="toolbar"><Link className="ghost" to="/products">← Productos</Link><div className="row-actions"><Link className="primary" to="/invoices">Cargar factura</Link><button className="secondary" onClick={()=>setEditing(true)}>Editar producto</button></div></div><article className="card product-details"><div className="product-detail-intro">{p.imageVersion?<img className="product-detail-image" src={productImage(p)} alt={p.name}/>:<div className="product-detail-image placeholder">Sin imagen</div>}<div><p className="eyebrow">{p.category}</p><h2><ProductLink id={p.id} name={p.name}/></h2><p>SKU interno: <strong>{p.sku}</strong></p><span className={`status ${p.active?'good':'low'}`}>{p.active?'Activo':'Inactivo'}</span> <span className={`status ${p.stock<=p.minimumStock?'low':'good'}`}>{p.stock<=p.minimumStock?'Stock bajo':'Disponible'}</span></div></div><dl className="product-detail-fields"><div><dt>Formato</dt><dd>{purchaseUnit(p)}</dd></div><div><dt>Stock actual</dt><dd>{p.stock} {stockUnit(p)}{p.unit==='keg'&&<small>Equivale a {quantity.toFixed(3)} kegs de {p.kegSizeLitres} L</small>}</dd></div><div><dt>Stock mínimo</dt><dd>{p.minimumStock} {stockUnit(p)}</dd></div><div><dt>Capacidad</dt><dd>{p.unit==='keg'?`${p.kegSizeLitres} L por keg`:p.unit.toLowerCase()==='l'?'1.000 ml por litro':p.unit.toLowerCase()==='ml'?'1 ml por unidad':p.volumeMl?`${p.volumeMl} ml por ${p.unit}`:'Sin configurar'}</dd></div><div><dt>Costo de la última recepción</dt><dd>{euro.format(p.costPrice)} por {purchaseUnit(p)}</dd></div><div><dt>Costo histórico promedio</dt><dd>{euro.format(weightedCost)} por {purchaseUnit(p)}<small>{purchases.length?`${purchases.length} compra${purchases.length===1?'':'s'} registradas`:'Sin historial; usa costo actual'}</small></dd></div><div><dt>Rango histórico</dt><dd>{euro.format(lowestCost)} - {euro.format(highestCost)}</dd></div><div><dt>Mejor proveedor histórico</dt><dd>{bestSupplier?`${bestSupplier.name} · ${euro.format(bestSupplier.averageCost)}`:'Sin compras registradas'}</dd></div><div><dt>Precio de venta</dt><dd>{euro.format(p.sellingPrice)} por {purchaseUnit(p)}</dd></div><div><dt>Margen potencial</dt><dd>{margin.toFixed(1)}%</dd></div><div><dt>Margen histórico promedio</dt><dd>{historicMargin.toFixed(1)}%<small>{costChange===0?'Costo actual en línea con el promedio':`${costChange>0?'+':''}${costChange.toFixed(1)}% vs costo histórico`}</small></dd></div><div><dt>Valor del stock</dt><dd>{euro.format(quantity*p.costPrice)}</dd></div><div><dt>Ingresos potenciales</dt><dd>{euro.format(quantity*p.sellingPrice)}</dd></div><div><dt>Beneficio potencial</dt><dd>{euro.format(quantity*(p.sellingPrice-p.costPrice))}</dd></div></dl></article><article className="card product-detail-section"><h3>Proveedores y SKU</h3><div className="table-wrap"><table><thead><tr><th>Proveedor</th><th>SKU del proveedor</th><th>Contacto</th><th>Email</th><th>Teléfono</th><th>Tax ID</th></tr></thead><tbody>{p.supplierSkus.map(link=><tr key={link.supplier.id+':'+link.sku}><td>{link.supplier.name}</td><td>{link.sku}</td><td>{link.supplier.contactName||'—'}</td><td>{link.supplier.email||'—'}</td><td>{link.supplier.phone||'—'}</td><td>{link.supplier.taxId||'—'}</td></tr>)}{!p.supplierSkus.length&&<tr><td colSpan={6} className="empty">Sin proveedores asignados.</td></tr>}</tbody></table></div></article>{supplierStats.length>0&&<article className="card product-detail-section"><h3>Costos por proveedor</h3><div className="table-wrap"><table><thead><tr><th>Proveedor</th><th>Cantidad comprada</th><th>Costo promedio</th><th>Último costo</th><th>Última compra</th></tr></thead><tbody>{supplierStats.map(entry=><tr key={entry.id}><td>{entry.name}</td><td>{entry.quantity} {purchaseUnit(p)}</td><td>{euro.format(entry.averageCost)}</td><td>{euro.format(entry.lastCost)}</td><td>{entry.lastDate}</td></tr>)}</tbody></table></div></article>}<article className="card product-detail-section"><h3>Compras en facturas</h3><div className="table-wrap"><table><thead><tr><th>Factura</th><th>Fecha</th><th>Proveedor</th><th>SKU utilizado</th><th>Cantidad</th><th>Costo unitario</th><th>Total</th></tr></thead><tbody>{purchases.map(item=><tr key={item.id}><td><Link to="/invoices">{item.invoiceNumber}</Link></td><td>{item.invoiceDate}</td><td>{item.supplierName}</td><td>{item.supplierSku||p.sku}</td><td>{item.quantity} {purchaseUnit(p)}</td><td>{euro.format(item.unitCost)}</td><td>{euro.format(item.lineTotal)}</td></tr>)}{!purchases.length&&<tr><td colSpan={7} className="empty">Sin compras registradas en facturas.</td></tr>}</tbody></table></div></article><article className="card product-detail-section"><h3>Historial de stock</h3><StockBalance result={reconciliation} error={reconciliationError} retry={()=>refresh(v=>v+1)}/>{error&&<div className="error" role="alert">{error}</div>}{loading?<p>Cargando movimientos…</p>:<div className="table-wrap"><table><thead><tr><th>Fecha</th><th>Movimiento</th><th>Cantidad</th><th>Referencia</th><th>Motivo</th></tr></thead><tbody>{movements.map(m=><tr key={m.id}><td>{new Date(m.createdAt).toLocaleString('es')}</td><td>{movementNames[m.movementType]}</td><td>{m.quantityChange>0?'+':''}{m.quantityChange} {m.quantityUnit??'· unidad no registrada'}</td><td>{m.referenceType==='SALES_REPORT'?<Link to="/sales-reports">Reporte #{m.referenceId}</Link>:m.referenceType==='INVOICE'?<Link to="/invoices">Factura #{m.referenceId}</Link>:'—'}</td><td>{m.reason||'—'}</td></tr>)}{!movements.length&&!error&&<tr><td colSpan={5} className="empty">Sin movimientos registrados.</td></tr>}</tbody></table></div>}</article>{editing&&<ProductForm product={p} suppliers={suppliers} onClose={()=>setEditing(false)} onDone={async()=>{setEditing(false);refresh(v=>v+1);await reload()}}/>}</>
}

const unknownBalanceReasons={
 MISSING_OPENING:'No se registró un saldo inicial para este producto.',
 INCOMPATIBLE_UNIT:'El saldo inicial o los movimientos usan otra unidad. No se suman cantidades incompatibles.',
 UNDOCUMENTED_MOVEMENT_UNIT:'Hay movimientos antiguos sin unidad confirmada.',
}
function StockBalance({result,error,retry}:{result?:StockReconciliation;error:string;retry:()=>void}){
 if(error)return <p className="error" role="alert">{error} <button type="button" className="secondary" onClick={retry}>Reintentar</button></p>
 if(!result)return <p className="section-copy" role="status">Comprobando la conciliación de stock…</p>
 if(result.status==='UNKNOWN')return <p className="section-copy"><strong>Conciliación no verificable.</strong> {result.reason&&unknownBalanceReasons[result.reason]}</p>
 return <p className="section-copy">
  <strong>{result.status==='VERIFIED'?'Stock conciliado.':'Diferencia de stock.'}</strong>{' '}
  Saldo inicial {result.openingQuantity} + movimientos netos ({result.movementTotal}) = {result.expectedQuantity} {result.unit}; saldo registrado {result.currentQuantity} {result.unit}.
 </p>
}
