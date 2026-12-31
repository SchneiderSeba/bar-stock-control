export type SheetCell={personId:number;slot:number;column:number}
export type GuideCell=SheetCell & {personIndex:number}
export type GuideKind='selected'|'row'|'column'|''

/** Resolve a stable employee ID against the current filtered order, never an old row index. */
export function resolveGuide(cell:SheetCell|null,personIds:number[],columns:number,slots:number[]):GuideCell|null{
  if(!cell)return null
  const personIndex=personIds.indexOf(cell.personId)
  if(personIndex<0||cell.slot<0||cell.slot>=slots[personIndex]||cell.column<0||cell.column>=columns)return null
  return {...cell,personIndex}
}

/** Only left of the selected cell in the same interval row and above in its exact subcolumn. */
export function guideKind(active:GuideCell|null,personIndex:number,slot:number,column:number):GuideKind{
  if(!active)return ''
  if(active.personIndex===personIndex&&active.slot===slot){
    if(column===active.column)return 'selected'
    if(column<active.column)return 'row'
  }
  if(column===active.column&&(personIndex<active.personIndex||(personIndex===active.personIndex&&slot<active.slot)))return 'column'
  return ''
}

export function cellAddress(target:EventTarget|null):SheetCell|null{
  if(!(target instanceof Element))return null
  const cell=target.closest<HTMLElement>('td[data-sheet-person]')
  if(!cell)return null
  const personId=Number(cell.dataset.sheetPerson),slot=Number(cell.dataset.sheetSlot),column=Number(cell.dataset.sheetColumn)
  return [personId,slot,column].every(Number.isSafeInteger)?{personId,slot,column}:null
}
