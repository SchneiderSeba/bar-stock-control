import {getDocument,GlobalWorkerOptions,type RenderTask} from 'pdfjs-dist/legacy/build/pdf.mjs'
import workerUrl from 'pdfjs-dist/legacy/build/pdf.worker.min.mjs?worker&url'

GlobalWorkerOptions.workerSrc=workerUrl

export type PdfPageImage={image:Blob;page:number;pageCount:number}
const aborted=()=>new DOMException('Vista previa cancelada.','AbortError')
const MAX_PIXELS=2_500_000
const MAX_SIDE=1800

/** Render a single page of the exact authorized PDF to PNG on the device.
 * Keep only one bounded canvas alive; no PDF content is sent to another service.
 */
export async function renderPdfPage(blob:Blob,page:number,signal:AbortSignal):Promise<PdfPageImage>{
 if(signal.aborted)throw aborted()
 if(!Number.isSafeInteger(page)||page<1||blob.type!=='application/pdf'||!blob.size||blob.size>1_500_000)
  throw new Error('El archivo recibido no es un PDF válido.')
 const data=new Uint8Array(await blob.arrayBuffer())
 if(signal.aborted)throw aborted()
 const loading=getDocument({
  data,standardFontDataUrl:new URL('/pdfjs-fonts/',window.location.origin).href,
  useSystemFonts:false,useWasm:false,stopAtErrors:true,enableXfa:false,maxImageSize:MAX_PIXELS,
  isOffscreenCanvasSupported:false,
 })
 let rendering:RenderTask|undefined,canvas:HTMLCanvasElement|undefined
 const cancel=()=>{rendering?.cancel();void loading.destroy().catch(()=>{})}
 signal.addEventListener('abort',cancel,{once:true})
 try{
  const doc=await loading.promise
  if(signal.aborted)throw aborted()
  if(page>doc.numPages)throw new Error('La página solicitada no existe.')
  const pdfPage=await doc.getPage(page)
  const base=pdfPage.getViewport({scale:1})
  if(!Number.isFinite(base.width)||!Number.isFinite(base.height)||base.width<=0||base.height<=0)
   throw new Error('El tamaño de la página no es válido.')
  // High enough for mobile pinch zoom, still bounded on low-memory devices.
  const scale=Math.min(2,MAX_SIDE/Math.max(base.width,base.height),Math.sqrt(MAX_PIXELS/(base.width*base.height)))
  const viewport=pdfPage.getViewport({scale})
  canvas=document.createElement('canvas')
  canvas.width=Math.max(1,Math.floor(viewport.width));canvas.height=Math.max(1,Math.floor(viewport.height))
  if(signal.aborted)throw aborted()
  rendering=pdfPage.render({canvas,viewport,background:'#ffffff'})
  await rendering.promise
  if(signal.aborted)throw aborted()
  const image=await new Promise<Blob>((resolve,reject)=>canvas!.toBlob(value=>value&&value.size?resolve(value):reject(new Error('No se pudo crear la imagen.')),'image/png'))
  if(signal.aborted)throw aborted()
  return {image,page,pageCount:doc.numPages}
 }finally{
  signal.removeEventListener('abort',cancel)
  if(canvas){canvas.width=0;canvas.height=0}
  await loading.destroy().catch(()=>{})
 }
}
