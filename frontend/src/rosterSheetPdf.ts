import {PDFDocument,StandardFonts,rgb, type PDFFont,type PDFPage} from 'pdf-lib'
import {documentDate,documentPages,documentPeriod,type DocumentPerson,type RosterSheetDocument} from './rosterSheetDocument'

const A3:[number,number]=[1190.55,841.89]
const MARGIN=26, NAME=185, ROW=20, TOP=112, BOTTOM=36
const ink=rgb(.13,.18,.12),grid=rgb(.78,.82,.77),light=rgb(.95,.97,.94),green=rgb(.85,.93,.79)

// Standard PDF fonts keep the report searchable. For characters outside WinAnsi, use a small local canvas glyph image instead of dropping names.
function measure(text:string,font:PDFFont,size:number,bold=false){
  try{font.encodeText(text);return font.widthOfTextAtSize(text,size)}catch{
    const canvas=document.createElement('canvas'),ctx=canvas.getContext('2d')
    if(!ctx)throw new Error('No se puede representar el nombre en el PDF.')
    ctx.font=`${bold?'bold ':''}${size}px sans-serif`;return ctx.measureText(text).width
  }
}
function wrap(text:string,font:PDFFont,size:number,width:number,bold=false){
  const lines:string[]=[];let line=''
  for(const token of text.replace(/[\u0000-\u001f\u007f]/g,' ').split(/\s+/)){
    if(!token)continue
    const combined=line?line+' '+token:token
    if(measure(combined,font,size,bold)<=width){line=combined;continue}
    if(line){lines.push(line);line=''}
    for(const char of Array.from(token)){
      if(line&&measure(line+char,font,size,bold)>width){lines.push(line);line=''}
      line+=char
    }
  }
  if(line||!lines.length)lines.push(line)
  return lines
}
async function drawText(pdf:PDFDocument,page:PDFPage,text:string,x:number,baseline:number,font:PDFFont,size:number,bold=false){
  try{font.encodeText(text);page.drawText(text,{x,y:baseline,size,font,color:ink});return}catch{/* Local fallback for glyphs without a PDF standard-font encoding. */}
  const canvas=document.createElement('canvas'),ctx=canvas.getContext('2d')
  if(!ctx)throw new Error('No se puede representar texto en el PDF.')
  const scale=3,width=Math.max(1,Math.ceil(measure(text,font,size,bold)+2)),height=Math.ceil(size*1.6)
  canvas.width=width*scale;canvas.height=height*scale
  ctx.scale(scale,scale);ctx.font=`${bold?'bold ':''}${size}px sans-serif`;ctx.fillStyle='#212e1f';ctx.textBaseline='alphabetic';ctx.fillText(text,0,size*1.12)
  const png=await pdf.embedPng(canvas.toDataURL('image/png'))
  page.drawImage(png,{x,y:baseline-height+size*1.12,width,height})
}
const label=(person:DocumentPerson,continued:boolean)=>person.name+(person.inactive?' (inactivo)':'')+(continued?' (cont.)':'')

/** Build a true local PDF, no server request, no hidden HTML, no screenshot of a scrolled/edited grid. */
export async function rosterPdf(doc:RosterSheetDocument):Promise<Uint8Array>{
  if(doc.days.length!==14)throw new Error('La planilla debe contener 14 días.')
  const pdf=await PDFDocument.create();pdf.setTitle('BarStock · Horarios planificados');pdf.setCreator('BarStock')
  const font=await pdf.embedFont(StandardFonts.Helvetica),bold=await pdf.embedFont(StandardFonts.HelveticaBold)
  const [width,height]=A3, tableWidth=width-MARGIN*2, cell=(tableWidth-NAME)/28
  const capacity=Math.floor((height-TOP-BOTTOM)/ROW)
  const nameLines=(person:DocumentPerson,continued:boolean)=>wrap(label(person,continued),bold,10,NAME-14,true)
  const pages=documentPages(doc,capacity,(person,continued)=>Math.max(1,Math.ceil((nameLines(person,continued).length*12+6)/ROW)))
  const filterLines=wrap(doc.filter?'Filtro: '+doc.filter:'Todos los empleados visibles',font,9,tableWidth)
  for(let i=0;i<pages.length;i++){
    const page=pdf.addPage(A3)
    await drawText(pdf,page,'BARSTOCK | Horarios planificados',MARGIN,height-32,bold,19,true)
    await drawText(pdf,page,documentPeriod(doc.days)+' | Europe/Dublin | +1 = salida al día siguiente',MARGIN,height-51,font,10)
    for(const [index,line] of filterLines.slice(0,2).entries())await drawText(pdf,page,line+(index===1&&filterLines.length>2?' …':''),MARGIN,height-65-index*11,font,9)
    const headerY=height-TOP
    page.drawRectangle({x:MARGIN,y:headerY,width:tableWidth,height:27,color:light,borderColor:grid,borderWidth:.5})
    await drawText(pdf,page,'Empleado',MARGIN+7,headerY+9,bold,10,true)
    for(let d=0;d<14;d++){
      const x=MARGIN+NAME+d*cell*2,day=documentDate(doc.days[d])
      page.drawLine({start:{x,y:headerY},end:{x,y:headerY+27},color:grid,thickness:.6})
      await drawText(pdf,page,day,x+(cell*2-measure(day,bold,8,true))/2,headerY+17,bold,8,true)
      await drawText(pdf,page,'Inicio',x+(cell-measure('Inicio',font,7))/2,headerY+5,font,7)
      await drawText(pdf,page,'Fin',x+cell+(cell-measure('Fin',font,7))/2,headerY+5,font,7)
    }
    let y=headerY
    if(!pages[i].length)await drawText(pdf,page,'No hay empleados para este filtro.',MARGIN+8,y-18,font,10)
    for(const row of pages[i]){
      const h=ROW*row.weight;y-=h
      page.drawRectangle({x:MARGIN,y,width:tableWidth,height:h,borderColor:grid,borderWidth:.5})
      if(row.showName){
        page.drawRectangle({x:MARGIN,y,width:NAME,height:h,color:light,borderColor:grid,borderWidth:.5})
        for(const [j,line] of nameLines(row.person,row.continued).entries())await drawText(pdf,page,line,MARGIN+7,y+h-14-j*12,bold,10,true)
      }
      for(const [d,interval] of row.cells.entries())for(const [part,text] of [interval.start,interval.end].entries()){
        const x=MARGIN+NAME+(d*2+part)*cell
        page.drawRectangle({x,y,width:cell,height:h,...(text?{color:green}:{}),borderColor:grid,borderWidth:.45})
        if(text)await drawText(pdf,page,text,x+(cell-measure(text,font,8))/2,y+h/2-3,font,8)
      }
    }
    await drawText(pdf,page,'Horario planificado · No representa fichajes ni horas reales.',MARGIN,20,font,8)
    const n=`Página ${i+1} de ${pages.length}`;await drawText(pdf,page,n,width-MARGIN-measure(n,font,8),20,font,8)
  }
  return pdf.save()
}
