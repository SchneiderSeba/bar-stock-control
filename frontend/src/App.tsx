import {useCallback,useEffect,useRef,useState,type ReactNode} from 'react'
import {Navigate,Route,Routes,useLocation} from 'react-router-dom'
import {api,locationsApi} from './api'
import {MasterPanel,CompanySettings} from './Companies'
import {support,leaveSupport} from './companyScope'
import {AuthGate,Account,Users} from './Auth'
import Dashboard from './Dashboard'
import Stock from './Stock'
import Products from './Products'
import Invoices from './Invoices'
import Suppliers from './Suppliers'
import PurchaseOrders from './PurchaseOrders'
import Locations from './Locations'
import SalesReports from './SalesReports'
import Recipes from './Recipes'
import ProductDetails from './ProductDetails'
import CashTipPayout from './CashTipPayout'
import GeneralDashboard from './GeneralDashboard'
import GeneralShifts from './GeneralShifts'
import GeneralEmployees from './GeneralEmployees'
import EmployeeHome from './EmployeeHome'
import ManagersNotes from './ManagersNotes'
import TestData from './TestData'
import {isTestWorkspace,switchWorkspace} from './testWorkspace'
import type {User} from './types'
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
 return <AuthGate themeToggle={themeToggle}>{(user,onLogout)=>user.role==='MASTER'&&!support?<MasterPanel user={user} onLogout={onLogout} themeToggle={themeToggle}/>:user.role==='EMPLOYEE'?<EmployeeHome key={user.id} user={user} onLogout={onLogout} themeToggle={themeToggle}/>:<Inventory key={user.id} user={user} onLogout={onLogout} themeToggle={themeToggle}/>}</AuthGate>
}
function Inventory({user,onLogout,themeToggle}:{user:User;onLogout:()=>void;themeToggle:ReactNode}){
 const location=useLocation()
 const sandbox=['ADMIN','COMPANY_ADMIN','MASTER'].includes(user.role)&&isTestWorkspace()
 const testDataPage=location.pathname==='/test-data'
 const title=location.pathname.startsWith('/products/')?'Detalle del producto':location.pathname==='/sales-reports'?'Reportes de ventas':location.pathname==='/recipes'?'Recetas':location.pathname==='/products'?'Productos':location.pathname==='/users'?'Usuarios':location.pathname==='/stock'?'Stock control':location.pathname==='/suppliers'?'Suppliers':location.pathname==='/invoices'?'Supplier invoices':location.pathname==='/purchase-orders'?'Pedidos a proveedores':location.pathname==='/locations'?'Localización':'Dashboard'
 const general=location.pathname.startsWith('/general')
 const generalTitle=location.pathname==="/general/shifts"?"Turnos y horas":location.pathname.startsWith("/general/employees")?"Empleados":location.pathname==="/general/cash-tips"?"Cash Tip Payout":location.pathname==="/general/managers-notes"?"Managers Notes":"Dashboard general"
 return <div className="app-shell">
  <Navigation general={general} admin={['ADMIN','COMPANY_ADMIN','MASTER'].includes(user.role)}/>
  <main className="workspace">
   <header className="workspace-header">
    <div className="workspace-heading"><p>{general?'General Management':'Bar Management'}</p><h1>{testDataPage?'Datos de prueba':general?generalTitle:title}</h1></div>
    <div className="header-actions">{themeToggle}<Account user={user} onLogout={onLogout}/></div>
   </header>
   <div className="workspace-content">
    {user.role==='MASTER'&&support&&<div className="test-banner"><strong>Soporte master · {support.name}</strong><button className="secondary" onClick={leaveSupport}>Volver a empresas</button></div>}
    {sandbox&&<div className="test-banner"><strong>Área de prueba · Datos ficticios</strong><button className="secondary" onClick={()=>switchWorkspace(false)}>Volver a datos reales</button></div>}
    {testDataPage?(['ADMIN','COMPANY_ADMIN','MASTER'].includes(user.role)?<TestData/>:<Navigate to="/" replace/>):general?<GeneralRoutes user={user}/>:<BarRoutes user={user}/>}
   </div>
  </main>
 </div>
}
function GeneralRoutes({user}:{user:User}){
 return <Routes>
  <Route path="/general" element={<GeneralDashboard/>}/>
  <Route path="/general/shifts" element={<GeneralShifts/>}/>
  <Route path="/general/employees" element={<GeneralEmployees user={user}/>}/>
  <Route path="/general/employees/:id" element={<GeneralEmployees user={user}/>}/>
  <Route path="/general/cash-tips" element={<CashTipPayout/>}/>
  <Route path="/general/managers-notes" element={<ManagersNotes/>}/>
  <Route path="*" element={<Navigate to="/general" replace/>}/>
 </Routes>
}

const loadBarDashboard=()=>Promise.all([api.dashboard(),api.productSummaries()])
const noRefresh=async()=>{}

function BarRoutes({user}:{user:User}){
 const admin=['ADMIN','COMPANY_ADMIN','MASTER'].includes(user.role)
 const {pathname}=useLocation()
 return <Routes>
  {admin&&<Route path="/locations" element={<BarData key="locations" load={locationsApi.list}>{(locations,reload)=><Locations locations={locations} reload={reload}/>}</BarData>}/>}
  {admin&&<Route path="/users" element={<>{user.multiTenant&&!isTestWorkspace()&&<CompanySettings/>}<Users user={user}/></>}/>}
  <Route path="/" element={<BarData key="dashboard" load={loadBarDashboard}>{([data,products])=><Dashboard data={data} products={products}/>}</BarData>}/>
  <Route path="/products" element={<BarData key="products" load={api.suppliers}>{(suppliers,reload)=><Products suppliers={suppliers} reload={reload}/>}</BarData>}/>
  <Route path="/products/:id" element={<BarData key={pathname} load={api.suppliers}>{(suppliers,reload)=><ProductDetails suppliers={suppliers} reload={reload}/>}</BarData>}/>
  <Route path="/recipes" element={<BarData key="recipes" load={api.productSummaries}>{products=><Recipes products={products}/>}</BarData>}/>
  <Route path="/stock" element={<Stock reload={noRefresh} user={user}/>}/>
  <Route path="/suppliers" element={<BarData key="suppliers" load={api.suppliers}>{(suppliers,reload)=><Suppliers suppliers={suppliers} reload={reload}/>}</BarData>}/>
  <Route path="/sales-reports" element={<SalesReports/>}/>
  {admin&&<Route path="/purchase-orders" element={<BarData key="purchase-orders" load={api.suppliers}>{suppliers=><PurchaseOrders user={user} suppliers={suppliers}/>}</BarData>}/>}
  <Route path="/invoices" element={<BarData key="invoices" load={api.suppliers}>{(suppliers,reload)=><Invoices suppliers={suppliers} reload={reload}/>}</BarData>}/>
  <Route path="*" element={<Navigate to="/" replace/>}/>
 </Routes>
}

function BarData<T>({load,children}:{load:()=>Promise<T>;children:(data:T,reload:()=>Promise<void>)=>ReactNode}){
 const [data,setData]=useState<T>()
 const [error,setError]=useState('')
 const [loading,setLoading]=useState(true)
 const generation=useRef(0)
 const reload=useCallback(async()=>{
  const requestId=++generation.current
  setLoading(true)
  setError('')
  try{
   const next=await load()
   if(requestId===generation.current)setData(next)
  }catch(e){
   if(requestId===generation.current)setError(e instanceof Error?e.message:'No se pudieron cargar los datos.')
  }finally{
   if(requestId===generation.current)setLoading(false)
  }
 },[load])
 useEffect(()=>{
  void reload()
  return ()=>{++generation.current}
 },[reload])
 return <>
  {error&&<div className="error" role="alert">{error} <button type="button" className="secondary" onClick={reload}>Reintentar</button></div>}
  {loading&&<div className="loading" role="status">Actualizando el bar…</div>}
  {data!==undefined&&children(data,reload)}
 </>
}
