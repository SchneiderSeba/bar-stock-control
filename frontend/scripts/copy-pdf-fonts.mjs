import {cpSync, mkdirSync} from 'node:fs'
import {fileURLToPath} from 'node:url'
const source=fileURLToPath(new URL('../node_modules/pdfjs-dist/standard_fonts/',import.meta.url))
const target=fileURLToPath(new URL('../public/pdfjs-fonts/',import.meta.url))
// The report uses Standard14 fonts. Ship local substitutes (and their licenses),
// so the browser never needs a CDN or missing-font fallback.
mkdirSync(target,{recursive:true})
cpSync(source,target,{recursive:true})
