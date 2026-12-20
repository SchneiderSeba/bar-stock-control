import {businessToday} from './businessCalendar'
import {useState,type FormEvent} from 'react'
import {api} from './api'
import type {MenuRecipe,ProductSummary,ProductMixPreview,ProductMixRecipe,SalesReport} from './types'
import './product-mix.css'

const empty=(itemName:string):ProductMixRecipe=>({itemName,ignored:false,components:[],recipeId:null})

export default function ProductMixForm({onUploaded}:{onUploaded:(report:SalesReport)=>void}){
 const [file,setFile]=useState<File>(),[preview,setPreview]=useState<ProductMixPreview>(),[products,setProducts]=useState<ProductSummary[]>([]),[menuRecipes,setMenuRecipes]=useState<MenuRecipe[]>([])
 const [recipes,setRecipes]=useState<Record<string,ProductMixRecipe>>({}),[period,setPeriod]=useState<'DAILY'|'WEEKLY'|'MONTHLY'>('MONTHLY')
 const [startDate,setStartDate]=useState(businessToday),[search,setSearch]=useState(''),[onlyUnresolved,setOnlyUnresolved]=useState(true)
 const [busy,setBusy]=useState(false),[error,setError]=useState('')
 const valid=(recipe:ProductMixRecipe)=>recipe.ignored||(recipe.recipeId?menuRecipes.some(r=>r.id===recipe.recipeId):recipe.components.length>0&&recipe.components.every(c=>products.some(p=>p.id===c.productId)&&Number(c.stockUnitsPerSale)>0&&Number.isFinite(Number(c.stockUnitsPerSale)))&&new Set(recipe.components.map(c=>c.productId)).size===recipe.components.length)
 function update(name:string,change:(current:ProductMixRecipe)=>ProductMixRecipe){setRecipes(current=>({...current,[name]:change(current[name]||empty(name))}))}
 async function choose(next?:File){setFile(next);setPreview(undefined);setRecipes({});setError('');if(!next)return
  if(!next.name.toLowerCase().endsWith('.zip')||next.size>2*1024*1024){setError('Selecciona un ZIP ProductMix de hasta 2 MB.');return}
  const match=next.name.match(/_(\d{4}-\d{2}-\d{2})_\d{4}-\d{2}-\d{2}\.zip$/i);if(match)setStartDate(match[1])
  setBusy(true);try{const body=new FormData();body.append('file',next);const [result,catalog,savedRecipes]=await Promise.all([api.previewProductMix(body),api.productSummaries(),api.recipes()]);setPreview(result);setProducts(catalog.filter(p=>p.active));setMenuRecipes(savedRecipes);setRecipes(Object.fromEntries(result.items.map(item=>[item.itemName,item.recipe||empty(item.itemName)])))}
  catch(e){setError(e instanceof Error?e.message:'No se pudo leer el ZIP.')}finally{setBusy(false)}
 }
 const unresolved=preview?.items.filter(item=>!valid(recipes[item.itemName]||empty(item.itemName))).length||0
 const shown=preview?.items.filter(item=>item.itemName.toLocaleLowerCase().includes(search.toLocaleLowerCase())&&(!onlyUnresolved||!valid(recipes[item.itemName]||empty(item.itemName))))||[]
 async function upload(event:FormEvent<HTMLFormElement>){event.preventDefault();if(!file||!preview||unresolved)return
  const newLinks=preview.items.filter(item=>recipes[item.itemName]?.recipeId&&recipes[item.itemName].recipeId!==item.recipe?.recipeId)
  if(newLinks.length&&!window.confirm(`¿Confirmar ${newLinks.length} vínculos nuevos entre ítems vendidos y recetas? Se reutilizarán en futuros reportes.`))return
  setBusy(true);setError('')
  try{const body=new FormData();body.append('file',file);body.append('period',period);body.append('startDate',startDate);body.append('mappings',JSON.stringify(preview.items.map(item=>recipes[item.itemName])));onUploaded(await api.uploadProductMix(body))}
  catch(e){setError(e instanceof Error?e.message:'No se pudo cargar ProductMix.')}finally{setBusy(false)}
 }
 return <article className="card sales-upload">
  <div className="card-head"><h3>Cargar ProductMix</h3><span>ZIP · hasta 2 MB</span></div>
  <p className="section-copy">El ZIP debe contener <code>All levels.csv</code>. Se excluyen automáticamente las filas cuyo Menu comienza por FOOD o LUNCH. Vincula los demás ítems con una receta de la sección Recetas o conserva un mapeo directo de productos. Marca servicios u otros ítems ajenos al inventario como «Sin stock». Los vínculos confirmados se reutilizan en futuros reportes.</p>
  <form className="form-grid" onSubmit={upload}>
   <label>Período<select value={period} disabled={busy} onChange={e=>setPeriod(e.target.value as typeof period)}><option value="DAILY">Por día</option><option value="WEEKLY">Por semana (7 días)</option><option value="MONTHLY">Por mes</option></select></label>
   <label>Fecha de inicio<input type="date" value={startDate} required disabled={busy} onChange={e=>setStartDate(e.target.value)}/></label>
   <label className="wide">Archivo ProductMix ZIP<input type="file" accept=".zip,application/zip" disabled={busy} onChange={e=>choose(e.target.files?.[0])}/></label>
   {preview&&<div className="wide product-mix-review">
    <p><strong>{preview.items.length} ítems con ventas</strong> · {unresolved} por decidir. Revisa los mapeos guardados antes de confirmar. El stock se expresa en L para kegs y en unidades para botellas y otros formatos.</p>
    <div className="product-mix-filters"><input aria-label="Buscar ítem vendido" placeholder="Buscar ítem vendido" value={search} onChange={e=>setSearch(e.target.value)}/><label><input type="checkbox" checked={onlyUnresolved} onChange={e=>setOnlyUnresolved(e.target.checked)}/> Solo pendientes</label><button type="button" className="ghost" disabled={!shown.length} onClick={()=>{if(!window.confirm(`¿Marcar ${shown.length} ítems visibles como «Sin stock»? Esas ventas no descontarán inventario.`))return;setRecipes(current=>{const next={...current};for(const item of shown)next[item.itemName]={itemName:item.itemName,ignored:true,components:[],recipeId:null};return next})}}>Marcar visibles sin stock</button></div>
    <div className="product-mix-list">{shown.map(item=>{const recipe=recipes[item.itemName]||empty(item.itemName);return <div className="product-mix-row" key={item.itemName}>
      <div><strong>{item.itemName}</strong><small>{item.sold} vendidos</small></div>
      <label><input type="checkbox" checked={recipe.ignored} onChange={e=>update(item.itemName,current=>({...current,ignored:e.target.checked,components:e.target.checked?[]:current.components,recipeId:e.target.checked?null:current.recipeId}))}/> Sin stock</label>
      {!recipe.ignored&&<div className="product-mix-components"><select aria-label={`Receta para ${item.itemName}`} value={recipe.recipeId||''} onChange={e=>update(item.itemName,current=>({...current,recipeId:e.target.value?Number(e.target.value):null,components:e.target.value?[]:current.components}))}><option value="">Sin receta vinculada</option>{menuRecipes.map(r=><option key={r.id} value={r.id}>{r.name}</option>)}</select>{!recipe.recipeId&&recipe.components.map((component,index)=>{const product=products.find(p=>p.id===component.productId);return <div className="product-mix-component" key={index}>
       <select aria-label={`Producto para ${item.itemName}`} value={component.productId} onChange={e=>update(item.itemName,current=>({...current,components:current.components.map((c,i)=>i===index?{...c,productId:Number(e.target.value)}:c)}))}><option value={0}>Seleccionar producto</option>{products.map(p=><option key={p.id} value={p.id}>{p.name} · {p.sku}</option>)}</select>
       <input aria-label={`Consumo por venta para ${item.itemName}`} type="number" min="0.000001" step="any" placeholder={`Consumo por venta${product?' ('+(product.unit==='keg'?'L':product.unit)+')':''}`} value={component.stockUnitsPerSale} onChange={e=>update(item.itemName,current=>({...current,components:current.components.map((c,i)=>i===index?{...c,stockUnitsPerSale:e.target.value}:c)}))}/>
       <button type="button" className="ghost" onClick={()=>update(item.itemName,current=>({...current,components:current.components.filter((_,i)=>i!==index)}))}>Quitar</button>
      </div>})}{!recipe.recipeId&&<button type="button" className="ghost" onClick={()=>update(item.itemName,current=>({...current,components:[...current.components,{productId:0,stockUnitsPerSale:''}]}))}>+ Producto directo</button>}</div>}
     </div>})}{!shown.length&&<p>No hay ítems con ese filtro.</p>}</div>
    </div>}
   {error&&<div className="wide error" role="alert">{error}</div>}
   <div className="wide form-actions"><button className="primary" disabled={busy||!preview||unresolved>0}>{busy?'Procesando…':unresolved?`Faltan ${unresolved} ítems`:'Subir y revisar ProductMix'}</button></div>
  </form>
 </article>
}
