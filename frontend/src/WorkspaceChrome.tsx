import {useEffect,useRef,useState} from 'react'
import {Link,NavLink,useLocation} from 'react-router-dom'
import type {Theme} from './theme'

const glyphs={
 bar:<><path d="M3 5h18l-9 10L3 5Z"/><path d="M12 15v5M7 20h10M6 8h12"/></>,
 dashboard:<><rect x="3" y="3" width="18" height="18" rx="2"/><path d="M3 9h18M10 9v12"/></>,
 stock:<><rect x="3" y="5" width="18" height="14" rx="2"/><path d="M3 10h18M3 14h18M10 7.5h4"/></>,
 box:<><path d="m3 7 9-4 9 4v10l-9 4-9-4V7Z"/><path d="m3 7 9 4 9-4m-9 4v10M7.5 5l9 4"/></>,
 recipe:<><path d="M4 19V5a2 2 0 0 1 2-2h13v18H6a2 2 0 0 1 0-4h13M8 7h7m-7 4h7"/></>,
 location:<><path d="M20 10c0 5-8 11-8 11S4 15 4 10a8 8 0 1 1 16 0Z"/><circle cx="12" cy="10" r="2.5"/></>,
 truck:<><path d="M3 5h11v12H3zM14 9h4l3 4v4h-7"/><circle cx="7" cy="18" r="2"/><circle cx="17" cy="18" r="2"/></>,
 invoice:<><path d="M5 3h10l4 4v14l-3-2-4 2-4-2-3 2V3Z"/><path d="M9 10h6m-6 4h6"/></>,
 chart:<><path d="M3 3v18h18M8 16v-4m5 4V8m5 8v-6"/></>,
 people:<><circle cx="9" cy="8" r="3"/><path d="M3 20v-2a5 5 0 0 1 5-5h2a5 5 0 0 1 5 5v2m1-15a3 3 0 0 1 0 6m5 9v-2a5 5 0 0 0-3-4.6"/></>,
 clock:<><circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/></>,
 tips:<><rect x="3" y="6" width="18" height="12" rx="2"/><circle cx="12" cy="12" r="2.5"/><path d="M6 12h.01M18 12h.01"/></>,
 test:<path d="M9 3h6m-5 0v7l-5 8a2 2 0 0 0 2 3h10a2 2 0 0 0 2-3l-5-8V3M8 16h8"/>,
 menu:<path d="M4 6h16M4 12h16M4 18h16"/>,
 close:<path d="m6 6 12 12M18 6 6 18"/>,
 sun:<><circle cx="12" cy="12" r="4"/><path d="M12 2v2m0 16v2M2 12h2m16 0h2M4.9 4.9l1.4 1.4m11.4 11.4 1.4 1.4m0-14.2-1.4 1.4M6.3 17.7l-1.4 1.4"/></>,
 moon:<path d="M20.9 13.4A9 9 0 0 1 10.6 3.1a9 9 0 1 0 10.3 10.3Z"/>,
}
export type IconName=keyof typeof glyphs
type Section=[to:string,label:string,icon:IconName]
const barSections:Section[]=[
 ['/', 'Dashboard','dashboard'],['/stock','Stock','stock'],['/products','Productos','box'],
 ['/recipes','Recetas','recipe'],['/suppliers','Proveedores','truck'],['/invoices','Facturas','invoice'],
 ['/sales-reports','Reportes de ventas','chart'],
]
const generalSections:Section[]=[
 ['/general','Dashboard','dashboard'],['/general/shifts','Turnos y horas','clock'],
 ['/general/employees','Empleados','people'],['/general/cash-tips','Cash Tip Payout','tips'],['/general/managers-notes','Managers Notes','invoice'],
]

export function Icon({name}:{name:IconName}){
 return <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">{glyphs[name]}</svg>
}

export function Brand(){
 return <div className="brand"><span className="brand-mark"><Icon name="bar"/></span><strong>BarStock</strong></div>
}

export function ThemeToggle({theme,onToggle}:{theme:Theme;onToggle:()=>void}){
 const dark=theme==='dark'
 return <button className="theme-toggle" type="button" onClick={onToggle} aria-label={dark?'Activar modo claro':'Activar modo oscuro'} title={dark?'Modo claro':'Modo oscuro'}><Icon name={dark?'sun':'moon'}/><span>{dark?'Modo claro':'Modo oscuro'}</span></button>
}

function NavigationLinks({general,admin,onNavigate}:{general:boolean;admin:boolean;onNavigate?:()=>void}){
 const sections:Section[]=[...(general?generalSections:barSections)]
 if(admin&&!general){sections.splice(sections.findIndex(s=>s[0]==='/invoices'),0,['/purchase-orders','Pedidos','invoice']);sections.push(['/users','Usuarios','people'])}
 if(admin)sections.push(['/locations','Localización','location'])
 if(admin)sections.push(['/test-data','Datos de prueba','test'])
 return <>
  <div className="nav-caption">Área de trabajo</div>
  <nav className="management-switch" aria-label="Áreas de gestión">
   <Link to="/" className={!general?'selected':undefined} onClick={onNavigate}>Bar Management</Link>
   <Link to="/general" className={general?'selected':undefined} onClick={onNavigate}>General Management</Link>
  </nav>
  <div className="nav-caption">Secciones</div>
  <nav className="workspace-nav" aria-label="Secciones de gestión">
   {sections.map(([to,label,icon])=><NavLink key={to} to={to} end={to==='/'||to==='/general'} onClick={onNavigate}><Icon name={icon}/>{label}</NavLink>)}
  </nav>
 </>
}

export function Navigation({general,admin}:{general:boolean;admin:boolean}){
 const dialog=useRef<HTMLDialogElement>(null)
 const trigger=useRef<HTMLButtonElement>(null)
 const [open,setOpen]=useState(false)
 const {pathname}=useLocation()
 useEffect(()=>{dialog.current?.close()},[pathname])
 useEffect(()=>{
  const desktop=window.matchMedia('(min-width: 769px)')
  const closeOnDesktop=()=>{if(desktop.matches)dialog.current?.close()}
  desktop.addEventListener('change',closeOnDesktop)
  return ()=>desktop.removeEventListener('change',closeOnDesktop)
 },[])
 const links=(onNavigate?:()=>void)=><NavigationLinks general={general} admin={admin} onNavigate={onNavigate}/>
 return <>
  <aside className="desktop-nav"><Brand/>{links()}</aside>
  <header className="mobile-topbar">
   <button ref={trigger} className="icon-button" type="button" onClick={()=>{dialog.current?.showModal();setOpen(true)}} aria-label="Abrir navegación" aria-haspopup="dialog" aria-controls="mobile-navigation" aria-expanded={open}><Icon name="menu"/></button>
   <Brand/>
  </header>
  <dialog ref={dialog} id="mobile-navigation" className="mobile-drawer" aria-label="Navegación de BarStock" onClose={()=>{setOpen(false);trigger.current?.focus()}}>
   <div className="drawer-heading"><Brand/><button autoFocus className="icon-button" type="button" onClick={()=>dialog.current?.close()} aria-label="Cerrar navegación"><Icon name="close"/></button></div>
   {links(()=>dialog.current?.close())}
  </dialog>
 </>
}
