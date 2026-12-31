import {spreadsheetRows} from './rosterSpreadsheet.ts'
import type {RosterPerson} from './weeklyRoster'

export type DocumentInterval={start:string;end:string}
export type DocumentPerson={name:string;inactive:boolean;intervalRows:DocumentInterval[][]}
export type RosterSheetDocument={days:string[];people:DocumentPerson[];filter:string}

/** Copy only confirmed visible scheduling data; never include employee IDs, notes, costs or actual hours. */
export function rosterDocument(days:string[],rows:RosterPerson[],filter:string):RosterSheetDocument{
  return {days:[...days],filter:filter.trim(),people:rows.map(person=>({name:person.name,inactive:person.active===false,
    intervalRows:spreadsheetRows(person,days,null).map(row=>row.map(({day,existing})=>({
      start:existing?.startsAt.slice(11,16)??'',end:existing?existing.endsAt.slice(11,16)+(existing.endsAt.slice(0,10)!==day?' +1':''):''
    })))}))}
}
export const documentDate=(day:string)=>new Intl.DateTimeFormat('es-ES',{weekday:'short',day:'2-digit',month:'2-digit',timeZone:'UTC'}).format(new Date(day+'T00:00:00Z'))
export const documentPeriod=(days:string[])=>days.length?days[0].split('-').reverse().join('/')+' – '+days[days.length-1].split('-').reverse().join('/'):''
export const documentFilename=(days:string[])=>'BarStock-Horarios-'+days[0]+'_'+days[days.length-1]+'.pdf'

/** Paginate subrows without ever dropping a split interval; repeat the employee name on continuation pages. */
export type SheetDocumentRow={person:DocumentPerson;cells:DocumentInterval[];continued:boolean;showName:boolean;weight:number}
export function documentPages(doc:RosterSheetDocument,maxWeight:number,nameWeight:(person:DocumentPerson,continued:boolean)=>number):SheetDocumentRow[][]{
  if(maxWeight<1)throw new Error('Invalid page size')
  const pages:SheetDocumentRow[][]=[[]]
  let remaining=maxWeight
  for(const person of doc.people){
    const intervals=person.intervalRows
    // Keep an employee together if its complete block fits on one fresh page.
    const initial=Math.max(1,nameWeight(person,false))
    if(initial>maxWeight||nameWeight(person,true)>maxWeight)throw new Error('El nombre del empleado es demasiado largo para la página.')
    if(initial+intervals.length-1>remaining&&initial+intervals.length-1<=maxWeight&&pages.at(-1)!.length){pages.push([]);remaining=maxWeight}
    intervals.forEach((cells,index)=>{
      let showName=index===0||pages.at(-1)!.length===0
      let continued=index!==0&&showName
      let weight=showName?Math.max(1,nameWeight(person,continued)):1
      if(weight>remaining){pages.push([]);remaining=maxWeight;showName=true;continued=index!==0;weight=Math.max(1,nameWeight(person,continued))}
      pages.at(-1)!.push({person,cells,continued,showName,weight});remaining-=weight
    })
  }
  return pages
}
