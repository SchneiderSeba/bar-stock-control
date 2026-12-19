export type Theme='light'|'dark'

export const THEME_STORAGE_KEY='barstock-theme'
export const THEME_COLORS:Record<Theme,string>={dark:'#111114',light:'#f8f8fb'}

export function resolveTheme(stored:string|null):Theme{
 return stored==='light'?'light':'dark'
}

export function readTheme(read=(key:string)=>localStorage.getItem(key)):Theme{
 try{return resolveTheme(read(THEME_STORAGE_KEY))}
 catch{return 'dark'}
}

export function applyTheme(theme:Theme){
 document.documentElement.dataset.theme=theme
 document.querySelector('meta[name="theme-color"]')?.setAttribute('content',THEME_COLORS[theme])
}

export function oppositeTheme(theme:Theme):Theme{return theme==='dark'?'light':'dark'}
