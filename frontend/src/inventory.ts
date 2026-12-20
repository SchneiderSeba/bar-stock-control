import type {Product,ProductFormat} from './types'
export const stockUnit=(p:ProductFormat)=>p.kegSizeLitres||p.unit.trim().toLowerCase()==='keg'?'L':p.unit
export const pricedQuantity=(p:Pick<Product,'unit'|'kegSizeLitres'|'stock'>)=>p.unit==='keg'?p.stock/(p.kegSizeLitres||50):p.stock
export const purchaseUnit=(p:ProductFormat)=>p.unit==='keg'?`keg de ${p.kegSizeLitres} L`:p.unit
