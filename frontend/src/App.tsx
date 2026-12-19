import {useEffect,useState,type ReactNode} from 'react'
import {Navigate,Route,Routes,useLocation} from 'react-router-dom'
import {api} from './api'
import {AuthGate,Account,Users} from './Auth'
import Dashboard from './Dashboard'
import Stock from './Stock'
import Products from './Products'
import Invoices from './Invoices'
import Suppliers from './Suppliers'
import SalesReports from './SalesReports'
import Recipes from './Recipes'
import ProductDetails from './ProductDetails'
import CashTipPayout from './CashTipPayout'
import GeneralDashboard from './GeneralDashboard'
import GeneralShifts from './GeneralShifts'
import GeneralEmployees from './GeneralEmployees'
import TestData from './TestData'
import {isTestWorkspace,switchWorkspace} from './testWorkspace'
import type {DashboardData,Invoice,Product,Supplier,User} from './types'
import {applyTheme,oppositeTheme,readTheme,resolveTheme,THEME_STORAGE_KEY} from './theme'
import {Navigation,ThemeToggle} from './WorkspaceChrome'

export default function App(){
 const [theme,setTheme]=useState(readTheme)
 useEffect(()=>{applyTheme(theme)},[theme])
 useEffect(()=>{
  const sync=(event:StorageEvent)=>{
   if(event.key===THEME_STORAGE_KEY||event.key===null)setTheme(resolveTheme(event.newValue))
  }
  window.addEventListener('storage',sync)
  return ()=>window.removeEventListener('storage',sync)
 },[])
 const themeToggle=<ThemeToggle theme={theme} onToggle={()=>{
  const next=oppositeTheme(theme)
  setTheme(next)
  try{localStorage.setItem(THEME_STORAGE_KEY,next)}catch{/* Theme still works without storage. */}
 }}/>
 return <AuthGate themeToggle={themeToggle}>{(user,onLogout)=><Inventory key={user.id} user={user} onLogout={onLogout} themeToggle={themeToggle}/>}</AuthGate>
}
function Inventory({user,onLogout,themeToggle}:{user:User;onLogout:()=>void;themeToggle:ReactNode}){
 const location=useLocation()
 const sandbox=user.role==='ADMIN'&&isTestWorkspace()
 const testDataPage=location.pathname==='/test-data'
 const [products,setProducts]=useState<Product[]>([]),[suppliers,setSuppliers]=useState<Supplier[]>([]),[invoices,setInvoices]=useState<Invoice[]>([]),[dashboard,setDashboard]=useState<DashboardData>(),[error,setError]=useState(''),[loading,setLoading]=useState(true)
 const reload=async()=>{setLoading(true);setError('');try{const [p,s,i,d]=await Promise.all([api.products(),api.suppliers(),api.invoices(),api.dashboard()]);setProducts(p);setSuppliers(s);setInvoices(i);setDashboard(d)}catch(e){setError(e instanceof Error?e.message:'Unable to load data')}finally{setLoading(false)}}
 useEffect(()=>{reload()},[])
 const title=location.pathname.startsWith('/products/')?'Detalle del producto':location.pathname==='/sales-reports'?'Reportes de ventas':location.pathname==='/recipes'?'Recetas':location.pathname==='/products'?'Productos':location.pathname==='/users'?'Usuarios':location.pathname==='/stock'?'Stock control':location.pathname==='/suppliers'?'Suppliers':location.pathname==='/invoices'?'Supplier invoices':'Dashboard'
 const general=location.pathname.startsWith('/general')
 const generalTitle=location.pathname==="/general/shifts"?"Turnos y horas":location.pathname.startsWith("/general/employees")?"Empleados":location.pathname==="/general/cash-tips"?"Cash Tip Payout":"Dashboard general"
 return <div className="app-shell">
  <Navigation general={general} admin={user.role==='ADMIN'}/>
  <main className="workspace">
   <header className="workspace-header">
    <div className="workspace-heading"><p>{general?'General Management':'Bar Management'}</p><h1>{testDataPage?'Datos de prueba':general?generalTitle:title}</h1></div>
    <div className="header-actions">{themeToggle}<Account user={user} onLogout={onLogout}/></div>
   </header>
   <div className="workspace-content">{sandbox&&<div className="test-banner"><strong>Área de prueba · Datos ficticios</strong><button className="secondary" onClick={()=>switchWorkspace(false)}>Volver a datos reales</button></div>}{testDataPage?(user.role==='ADMIN'?<TestData onChange={()=>{if(sandbox)reload()}}/>:<Navigate to="/" replace/>):general?<Routes><Route path="/general" element={<GeneralDashboard/>}/><Route path="/general/shifts" element={<GeneralShifts/>}/><Route path="/general/employees" element={<GeneralEmployees/>}/><Route path="/general/employees/:id" element={<GeneralEmployees/>}/><Route path="/general/cash-tips" element={<CashTipPayout/>}/><Route path="*" element={<Navigate to="/general" replace/>}/></Routes>:<>{error&&<div className="error" role="alert">{error}</div>}{loading?<div className="loading" role="status">Actualizando el bar…</div>:!dashboard?<button className="primary" onClick={reload}>Reintentar</button>:<Routes>{user.role==='ADMIN'&&<Route path="/users" element={<Users/>}/>}<Route path="/" element={<Dashboard data={dashboard} products={products}/>}/><Route path="/products/:id" element={<ProductDetails products={products} suppliers={suppliers} invoices={invoices} reload={reload}/>}/><Route path="/products" element={<Products products={products} suppliers={suppliers} reload={reload}/>}/><Route path="/recipes" element={<Recipes products={products}/>}/><Route path="/stock" element={<Stock products={products} reload={reload}/>}/><Route path="/suppliers" element={<Suppliers suppliers={suppliers} reload={reload}/>}/><Route path="/sales-reports" element={<SalesReports reload={reload}/>}/><Route path="/invoices" element={<Invoices invoices={invoices} products={products} suppliers={suppliers} reload={reload}/>}/><Route path="*" element={<Navigate to="/" replace/>}/></Routes>}</>}</div></main></div>
}
