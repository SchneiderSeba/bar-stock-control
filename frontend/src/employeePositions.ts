type Option={value:string;label:string;disabled?:boolean}

// The current server catalog is authoritative. A historical value belongs only to its existing row.
export function positionOptions(catalog:string[],isNew:boolean,stored?:string|null):Option[]{
 const current=stored??''
 const options:Option[]=[{value:'',label:isNew?'Seleccionar puesto':'Sin puesto registrado (histórico)',disabled:isNew||current!==''}]
 if(!isNew&&current!==''&&!catalog.includes(current))options.push({value:current,label:current+' (histórico)'})
 return [...options,...catalog.map(value=>({value,label:value}))]
}
export function positionAllowed(catalog:string[],selected:string,isNew:boolean,stored?:string|null):boolean {
 return catalog.includes(selected)||(!isNew&&selected===(stored??''))
}
