import {useEffect,useState,type FormEvent} from 'react'
import {api} from './api'
import ProductLink from './ProductLink'
import type {MenuRecipe,ProductSummary} from './types'
import './recipes.css'

type IngredientDraft={productId:number;amount:string;unit:'ml'|'L'}
const blank=():IngredientDraft=>({productId:0,amount:'',unit:'ml'})

export default function Recipes({products}:{products:ProductSummary[]}){
 const [recipes,setRecipes]=useState<MenuRecipe[]>([]),[loading,setLoading]=useState(true),[busy,setBusy]=useState(false),[error,setError]=useState('')
 const [editing,setEditing]=useState<number>(),[name,setName]=useState(''),[ingredients,setIngredients]=useState<IngredientDraft[]>([blank()])
 useEffect(()=>{api.recipes().then(setRecipes).catch(e=>setError(e instanceof Error?e.message:'No se pudieron cargar las recetas.')).finally(()=>setLoading(false))},[])
 function edit(recipe:MenuRecipe){setEditing(recipe.id);setName(recipe.name);setIngredients(recipe.ingredients.map(i=>({productId:i.productId,amount:String(i.amountMl),unit:'ml'})));setError('')}
 function reset(){setEditing(undefined);setName('');setIngredients([blank()]);setError('')}
 function change(index:number,patch:Partial<IngredientDraft>){setIngredients(current=>current.map((item,i)=>i===index?{...item,...patch}:item))}
 async function save(event:FormEvent<HTMLFormElement>){event.preventDefault();setError('')
  if(!name.trim()||ingredients.length===0||ingredients.some(i=>!i.productId||!Number.isFinite(Number(i.amount))||Number(i.amount)<=0)||new Set(ingredients.map(i=>i.productId)).size!==ingredients.length){setError('Indica nombre, productos distintos y cantidades positivas.');return}
  const body={name:name.trim(),ingredients:ingredients.map(i=>({productId:i.productId,amountMl:Math.round(Number(i.amount)*(i.unit==='L'?1000:1)*1000)/1000}))}
  setBusy(true);try{const result=editing?await api.updateRecipe(editing,body):await api.createRecipe(body);setRecipes(current=>[...current.filter(r=>r.id!==result.id),result].sort((a,b)=>a.name.localeCompare(b.name)));reset()}
  catch(e){setError(e instanceof Error?e.message:'No se pudo guardar la receta.')}finally{setBusy(false)}
 }
 return <>
  <article className="card"><div className="card-head"><h3>{editing?'Editar receta':'Nueva receta'}</h3><span>Ingredientes por venta</span></div>
   <p className="section-copy">Define cuánto consume una venta de esta receta. Puedes introducir cada producto en mililitros o litros; los reportes convertirán esa cantidad a la unidad de stock del producto.</p>
   <form onSubmit={save} className="recipe-form">
    <label>Nombre del ítem<input value={name} onChange={e=>setName(e.target.value)} maxLength={255} required disabled={busy} placeholder="Por ejemplo, Gin & Tonic"/></label>
    {ingredients.map((item,index)=><div className="recipe-ingredient" key={index}>
     <label>Producto<select value={item.productId} onChange={e=>change(index,{productId:Number(e.target.value)})} disabled={busy} required><option value={0}>Seleccionar producto</option>{products.filter(p=>p.active||p.id===item.productId).map(p=><option key={p.id} value={p.id}>{p.name} · {p.sku}</option>)}</select></label>
     <label>Cantidad<input type="number" min="0.001" step="any" value={item.amount} onChange={e=>change(index,{amount:e.target.value})} required disabled={busy}/></label>
     <label>Unidad<select value={item.unit} onChange={e=>{const unit=e.target.value as 'ml'|'L';change(index,{unit,amount:item.amount?String(Number(item.amount)*(unit==='L'?0.001:1000)):''})}} disabled={busy}><option value="ml">ml</option><option value="L">L</option></select></label>
     <button type="button" className="ghost" disabled={busy||ingredients.length===1} onClick={()=>setIngredients(current=>current.filter((_,i)=>i!==index))}>Quitar</button>
    </div>)}
    {error&&<div className="error" role="alert">{error}</div>}
    <div className="form-actions"><button type="button" className="ghost" disabled={busy} onClick={()=>setIngredients(current=>[...current,blank()])}>+ Producto</button>{editing&&<button type="button" className="secondary" disabled={busy} onClick={reset}>Cancelar</button>}<button className="primary" disabled={busy}>{busy?'Guardando…':editing?'Guardar cambios':'Crear receta'}</button></div>
   </form>
  </article>
  <article className="card"><div className="card-head"><h3>Recetas</h3><span>{recipes.length} registradas</span></div>
   {loading?<p>Cargando recetas…</p>:recipes.length===0?<p className="empty">Todavía no hay recetas.</p>:<div className="recipe-list">{recipes.map(recipe=><div className="recipe-card" key={recipe.id}><div><strong>{recipe.name}</strong><ul>{recipe.ingredients.map(i=><li key={i.productId}><ProductLink id={i.productId} name={products.find(p=>p.id===i.productId)?.name||`Producto ${i.productId}`}/> · {i.amountMl} ml</li>)}</ul></div><button type="button" className="ghost" onClick={()=>edit(recipe)}>Editar</button></div>)}</div>}
  </article>
 </>
}
