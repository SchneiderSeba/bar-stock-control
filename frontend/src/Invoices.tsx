import ProductLink from './ProductLink'
import InvoiceLineEditor, { type InvoiceLine } from './InvoiceLineEditor'
import InvoicePaymentDialog from './InvoicePaymentDialog'
import {
  useEffect,
  useMemo,
  useRef,
  useState,
  type ChangeEvent,
  type FormEvent
} from 'react'
import { NavLink } from 'react-router-dom'
import type { OCR, ProgressInfo } from 'runonweb/ocr'
import { api, inventoryRead } from './api'
import { purchaseUnit } from './inventory'
import { businessToday, euro } from './businessCalendar'
import { invoiceTotalCents, centsToEuros, invoiceLineCents } from './invoiceMoney'
import {
  parseInvoiceOcr,
  parseInvoiceOcrText,
  type InvoiceOcrCatalogItem,
  type InvoiceOcrDraft
} from './invoiceOcr'
import {PageButtons,useInvoicePage} from './InventoryPaging'
import type { InvoiceHeader, InvoiceLineSummary, InvoiceProduct, Supplier } from './types'

const emptyLine = (key: number): InvoiceLine => ({
  key,
  productId: '',
  quantity: '',
  unitCost: '',
  supplierSku: '',
  isNew: false,
  newSku: '',
  newName: '',
  category: '',
  unit: 'bottle',
  volumeMl: '',
  kegSizeLitres: '50',
  minimumStock: '0',
  sellingPrice: '0'
})

export default function Invoices({
  suppliers,
  reload
}: {
  suppliers: Supplier[]
  reload: () => Promise<void>
}) {
  const [open, setOpen] = useState(false)
  const [settling,setSettling]=useState<InvoiceHeader>()
  const emptyFilters={supplierId:'',status:'',q:'',from:'',to:''}
  const [filters,setFilters]=useState(emptyFilters)
  const [applied,setApplied]=useState(''),[filterError,setFilterError]=useState('')
  const list=useInvoicePage(applied), invoices=list.result?.items??[]
  function applyFilters(event:FormEvent<HTMLFormElement>){
    event.preventDefault()
    if(filters.from&&filters.to&&filters.from>filters.to){setFilterError('La fecha inicial debe ser anterior o igual a la final.');return}
    const query=new URLSearchParams()
    Object.entries(filters).forEach(([key,value])=>{if(value.trim())query.set(key,value.trim())})
    setApplied(query.toString());setFilterError('')
  }
  return (
    <>
      <div className="toolbar">
        <p className="section-copy">
          Carga los ítems de la factura para ingresar stock y actualizar sus
          costos.
        </p>
        <button className="primary" onClick={() => setOpen(true)}>
          ＋ Cargar factura
        </button>
      </div>
      <form className="form-grid invoice-filters" aria-label="Filtrar facturas" onSubmit={applyFilters}>
        <label>Número de factura<input maxLength={255} value={filters.q} onChange={e=>setFilters({...filters,q:e.target.value})} placeholder="Buscar número"/></label>
        <label>Proveedor<select value={filters.supplierId} onChange={e=>setFilters({...filters,supplierId:e.target.value})}><option value="">Todos</option>{suppliers.map(s=><option key={s.id} value={s.id}>{s.name}</option>)}</select></label>
        <label>Estado<select value={filters.status} onChange={e=>setFilters({...filters,status:e.target.value})}><option value="">Todos</option><option value="PENDING">Pendientes</option><option value="PAID">Pagadas</option><option value="OVERDUE">Vencidas</option></select></label>
        <label>Desde<input type="date" value={filters.from} onChange={e=>setFilters({...filters,from:e.target.value})}/></label>
        <label>Hasta<input type="date" value={filters.to} onChange={e=>setFilters({...filters,to:e.target.value})}/></label>
        {filterError&&<p className="wide error" role="alert">{filterError}</p>}
        <div className="wide form-actions"><button className="secondary" type="button" onClick={()=>{setFilters(emptyFilters);setApplied('');setFilterError('')}}>Limpiar filtros</button><button className="primary">Aplicar filtros</button></div>
      </form>
      <div className="table-wrap">
        <table>
          <thead>
            <tr>
              <th>Factura</th>
              <th>Proveedor</th>
              <th>Fecha</th>
              <th>Ítems</th>
              <th>Estado</th>
              <th>Total</th>
            </tr>
          </thead>
          <tbody>
            {list.error&&<tr><td colSpan={6} className="error" role="alert">{list.error} <button className="secondary" onClick={list.refresh}>Reintentar</button></td></tr>}
            {list.loading&&<tr><td colSpan={6} role="status">Cargando facturas…</td></tr>}
            {invoices.map((i) => (
              <tr key={i.id}>
                <td>{i.invoiceNumber}</td>
                <td>{i.supplierName}</td>
                <td>{i.invoiceDate}</td>
                <td><InvoiceDetails invoice={i}/></td>
                <td>
                  {i.status==='PAID'?<>{'Pagada'}{i.paymentDate?
                    <details><summary>Pago: {i.paymentDate}</summary><small>Registrado por {i.paymentRecordedBy} el {i.paymentRecordedAt?new Date(i.paymentRecordedAt).toLocaleString('es-IE',{timeZone:'Europe/Dublin'}):'—'}{i.paymentReference&&<> · Ref. {i.paymentReference}</>}</small></details>:
                    <small className="payment-history">Sin registro de pago</small>}</>:<>
                    {i.status==='OVERDUE'?'Vencida':'Pendiente'} <button className="secondary" onClick={()=>setSettling(i)}>Registrar pago</button>
                  </>}
                </td>
                <td>{euro.format(i.total)}</td>
              </tr>
            ))}
            {!invoices.length && !list.error && !list.loading && (
              <tr>
                <td colSpan={6} className="empty">
                  {applied?'No hay facturas que coincidan con los filtros.':'Sin facturas. Crea los ítems en Productos y registra la primera entrega.'}
                </td>
              </tr>
            )}
          </tbody>
        </table>
      </div>
      <PageButtons page={list.page} loading={list.loading} hasNext={list.result?.hasNext??false} onPage={list.setPage}/>
      {settling&&<InvoicePaymentDialog invoice={settling} onClose={()=>setSettling(undefined)} onDone={()=>{setSettling(undefined);list.refresh()}}/>}
      {open && (
        <InvoiceForm
          suppliers={suppliers}
          onClose={() => setOpen(false)}
          onDone={async () => {
            setOpen(false)
            list.setPage(0)
            list.refresh()
            await reload()
          }}
        />
      )}
    </>
  )
}

function InvoiceDetails({invoice}:{invoice:InvoiceHeader}){
 const [open,setOpen]=useState(false),[lines,setLines]=useState<InvoiceLineSummary[]>(),[error,setError]=useState(''),[revision,retry]=useState(0)
 useEffect(()=>{
  if(!open||lines!==undefined||invoice.lineCount===0)return
  const request=new AbortController()
  setError('')
  inventoryRead.invoiceLines(invoice.id,request.signal).then(result=>{
   if(!request.signal.aborted)setLines(result)
  }).catch((cause:unknown)=>{
   if(!request.signal.aborted)setError(cause instanceof Error?cause.message:'No se pudieron cargar las líneas.')
  })
  return ()=>request.abort()
 },[open,lines,invoice.id,invoice.lineCount,revision])
 return <details onToggle={event=>setOpen(event.currentTarget.open)}>
  <summary>{invoice.lineCount} {invoice.lineCount===1?'línea':'líneas'}</summary>
  {open&&invoice.lineCount>0&&(<>
   {error?<p className="error" role="alert">{error} <button className="secondary" onClick={()=>retry(value=>value+1)}>Reintentar</button></p>:lines===undefined?<p role="status">Cargando líneas…</p>:lines.map(item=><p key={item.id}>
    {item.supplierSku||item.internalSku} · <ProductLink id={item.productId} name={item.name}/><br/>
    {item.quantity} {purchaseUnit(item)} × {euro.format(item.unitCost)}
    {item.lineTotal!==undefined&&<> · {euro.format(item.lineTotal)}</>}
   </p>)}
  </>)}
 </details>
}

function InvoiceForm({
  suppliers,
  onClose,
  onDone
}: {
  suppliers: Supplier[]
  onClose: () => void
  onDone: () => Promise<void>
}) {
  const [lines, setLines] = useState<InvoiceLine[]>([emptyLine(1)]),
    [nextKey, setNextKey] = useState(2),
    [busy, setBusy] = useState(false),
    [error, setError] = useState('')
  const [supplierId, setSupplierId] = useState(''),
    [invoiceNumber, setInvoiceNumber] = useState(''),
    [invoiceDate, setInvoiceDate] = useState(
      businessToday()
    )
  const [scanning, setScanning] = useState(false),
    [scanStatus, setScanStatus] = useState(''),
    [scanProgress, setScanProgress] = useState<number>(),
    [ocrText, setOcrText] = useState(''),
    [scanNotice, setScanNotice] = useState(''),
    [previewUrl, setPreviewUrl] = useState(''),
    [manualOcrText, setManualOcrText] = useState(''),
    [detectedTotal, setDetectedTotal] = useState(''),
    [unmatchedRows, setUnmatchedRows] = useState<string[]>([])
  const ocrRef = useRef<OCR | null>(null)
  const [supplierCatalog,setSupplierCatalog]=useState<{supplierId:string; available:{product:InvoiceProduct;sku:string}[]}>()
  const [catalogError,setCatalogError]=useState<{supplierId:string;message:string}>()
  const [catalogRevision,refreshCatalog]=useState(0)
  const catalogErrorMessage=catalogError?.supplierId===supplierId?catalogError?.message:undefined
  const catalogReady=!!supplierId&&supplierCatalog?.supplierId===supplierId
  const catalogPending=!!supplierId&&!catalogReady&&!catalogErrorMessage
  useEffect(()=>{
    if(!supplierId)return
    const request=new AbortController()
    setCatalogError(undefined)
    inventoryRead.invoiceProducts(Number(supplierId),request.signal).then(options=>{
      if(!request.signal.aborted)setSupplierCatalog({supplierId,available:options.map(option=>({
        product:{id:option.productId,sku:option.internalSku,name:option.name,unit:option.unit,kegSizeLitres:option.kegSizeLitres},
        sku:option.supplierSku
      }))})
    }).catch((cause:unknown)=>{
      if(!request.signal.aborted)setCatalogError({supplierId,message:cause instanceof Error?cause.message:'No se pudo cargar el catálogo del proveedor.'})
    })
    return ()=>request.abort()
  },[supplierId,catalogRevision])
  const available=useMemo(()=>catalogReady?supplierCatalog?.available??[]:[],[catalogReady,supplierCatalog])
  const productsById=useMemo(()=>new Map(available.map(({product})=>[product.id,product])),[available])
  const cents = invoiceTotalCents(lines)
  const total = cents === null ? null : centsToEuros(cents)
  const detectedCents = invoiceLineCents('1', detectedTotal)
  const totalMismatch = !!detectedTotal && cents !== null && detectedCents !== null && detectedCents !== cents
  const totalText = total === null ? '—' : euro.format(total)

  useEffect(
    () => () => {
      void ocrRef.current?.dispose()
    },
    []
  )
  useEffect(
    () => () => {
      if (previewUrl) URL.revokeObjectURL(previewUrl)
    },
    [previewUrl]
  )

  const updateLine = (key: number, patch: Partial<InvoiceLine>) =>
    setLines((current) =>
      current.map((line) => (line.key === key ? { ...line, ...patch } : line))
    )
  const describeProgress = (info: ProgressInfo) => {
    setScanProgress(info.progress)
    setScanStatus(
      info.status === 'loading' || info.status === 'progress'
        ? 'Descargando el modelo OCR…'
        : info.status === 'ready'
          ? 'Modelo listo'
          : info.status === 'recognizing'
            ? 'Leyendo la factura…'
            : info.status === 'done'
              ? 'Lectura terminada'
              : 'Preparando OCR…'
    )
  }
  const catalog = (): InvoiceOcrCatalogItem[] =>
    available.map(({ product, sku }) => ({
      productId: product.id,
      productName: product.name,
      supplierSku: sku,
      aliases: [sku, product.sku]
    }))
  const applyDraft = (draft: InvoiceOcrDraft) => {
    if (draft.invoiceNumber) setInvoiceNumber(draft.invoiceNumber)
    if (draft.invoiceDate) setInvoiceDate(draft.invoiceDate)
    setDetectedTotal(draft.invoiceTotal)
    setUnmatchedRows(draft.unmatchedRows.slice(0, 8))
    const scanned = [
      ...draft.lines.map((line) => ({
        ...emptyLine(0),
        productId: String(line.productId),
        quantity: line.quantity,
        unitCost: line.unitCost,
        supplierSku: line.supplierSku,
        ocrSource: line.sourceText,
        ocrConfidence: line.confidence
      })),
      ...draft.unknownLines.map((line) => ({
        ...emptyLine(0),
        isNew: true,
        newSku: line.supplierSku,
        supplierSku: line.supplierSku,
        newName: line.productName,
        quantity: line.quantity,
        unitCost: line.unitCost,
        ocrSource: line.sourceText,
        ocrConfidence: line.confidence
      }))
    ]
    if (scanned.length) {
      let key = nextKey
      setLines(scanned.map((line) => ({ ...line, key: key++ })))
      setNextKey(key)
    }
    const incomplete = scanned.filter(
      (line) =>
        !line.quantity ||
        !line.unitCost ||
        (line.ocrConfidence !== undefined && line.ocrConfidence < 0.7)
    ).length
    const totalMessage = draft.invoiceTotal
      ? ` Total detectado: ${euro.format(Number(draft.invoiceTotal))}. `
      : ''
    const unmatchedMessage = draft.unmatchedRows.length
      ? `${draft.unmatchedRows.length} fila${draft.unmatchedRows.length === 1 ? '' : 's'} quedaron sin relacionar. `
      : ''
    setScanNotice(
      scanned.length
        ? `${draft.lines.length} producto${draft.lines.length === 1 ? '' : 's'} reconocido${draft.lines.length === 1 ? '' : 's'} y ${draft.unknownLines.length} nuevo${draft.unknownLines.length === 1 ? '' : 's'}. ${totalMessage}${unmatchedMessage}${incomplete ? `${incomplete} línea${incomplete === 1 ? '' : 's'} requieren revisión. ` : ''}Completa los datos marcados y revisa todo antes de registrar.`
        : 'El texto fue leído, pero no se identificaron líneas de producto. Revisa el texto detectado o agrega los ítems manualmente.'
    )
  }

  async function scanInvoice(event: ChangeEvent<HTMLInputElement>) {
    const file = event.target.files?.[0]
    event.target.value = ''
    if (!file) return
    if (!catalogReady) {
      setError('Selecciona el proveedor y espera a que cargue su catálogo.')
      return
    }
    if (!file.type.startsWith('image/')) {
      setError('Selecciona una fotografía o imagen de la factura.')
      return
    }
    if (file.size > 12 * 1024 * 1024) {
      setError('La imagen debe pesar como máximo 12 MB.')
      return
    }
    setError('')
    setScanNotice('')
    setOcrText('')
    setScanning(true)
    setScanProgress(undefined)
    setScanStatus('Preparando OCR…')
    setPreviewUrl((current) => {
      if (current) URL.revokeObjectURL(current)
      return URL.createObjectURL(file)
    })
    try {
      if (!ocrRef.current) {
        const { OCR } = await import('runonweb/ocr')
        ocrRef.current = new OCR({
          size: 'small',
          onProgress: describeProgress
        })
      }
      const result = await ocrRef.current.read(file)
      const draft = parseInvoiceOcr(result.lines, result.text, catalog())
      setOcrText(result.text)
      applyDraft(draft)
    } catch (cause) {
      setError(
        cause instanceof Error
          ? `No se pudo leer la factura: ${cause.message}`
          : 'No se pudo leer la factura. Prueba con una foto más nítida.'
      )
    } finally {
      setScanning(false)
      setScanProgress(undefined)
    }
  }

  function parseManualOcr() {
    if (!catalogReady) {
      setError('Selecciona el proveedor y espera a que cargue su catálogo.')
      return
    }
    if (!manualOcrText.trim()) {
      setError('Pega el texto de la factura para analizarlo.')
      return
    }
    setError('')
    setOcrText(manualOcrText)
    applyDraft(parseInvoiceOcrText(manualOcrText, catalog()))
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (cents === null) {
      setError('Revisa las cantidades (hasta 3 decimales), precios (hasta 2) y el importe máximo.')
      return
    }
    const f = new FormData(event.currentTarget)
    setBusy(true)
    setError('')
    try {
      await api.createInvoice({
        invoiceNumber,
        supplierId: Number(supplierId),
        invoiceDate,
        status: f.get('status'),
        notes: f.get('notes'),
        items: lines.map((line) => ({
          productId: line.isNew ? null : Number(line.productId),
          newProduct: line.isNew
            ? {
                sku: line.newSku,
                supplierSku: line.supplierSku,
                name: line.newName,
                category: line.category,
                unit: line.unit,
                kegSizeLitres:
                  line.unit === 'keg' ? Number(line.kegSizeLitres) : null,
                volumeMl:
                  line.unit === 'keg' || line.unit === 'L'
                    ? null
                    : Number(line.volumeMl) || null,
                minimumStock: Number(line.minimumStock),
                sellingPrice: Number(line.sellingPrice)
              }
            : null,
          quantity: Number(line.quantity),
          unitCost: Number(line.unitCost),
          supplierSku: line.supplierSku
        }))
      })
      await onDone()
    } catch (e) {
      setError(
        e instanceof Error ? e.message : 'No se pudo registrar la factura.'
      )
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="modal-backdrop">
      <section
        className="modal invoice-modal"
        role="dialog"
        aria-modal="true"
        aria-label="Cargar factura"
      >
        <div className="modal-head">
          <h2>Cargar factura</h2>
          <button
            aria-label="Cerrar"
            disabled={busy || scanning}
            onClick={onClose}
          >
            ×
          </button>
        </div>
        {!suppliers.length ? (
          <div className="form-grid">
            <p className="wide">Primero crea al menos un proveedor.</p>
            <NavLink to="/suppliers" className="primary">
              Ir a Proveedores
            </NavLink>
          </div>
        ) : (
          <form onSubmit={submit} className="form-grid">
            {error && (
              <div role="alert" className="wide error">
                {error}
              </div>
            )}
            <label>
              Número de factura
              <input
                name="invoiceNumber"
                required
                disabled={busy}
                value={invoiceNumber}
                onChange={(event) => setInvoiceNumber(event.target.value)}
              />
            </label>
            <label>
              Fecha
              <input
                name="invoiceDate"
                type="date"
                required
                value={invoiceDate}
                onChange={(event) => setInvoiceDate(event.target.value)}
                disabled={busy}
              />
            </label>
            <label>
              Proveedor
              <select
                name="supplierId"
                required
                disabled={busy || scanning}
                value={supplierId}
                onChange={(e) => {
                  setSupplierCatalog(undefined)
                  setCatalogError(undefined)
                  setSupplierId(e.target.value)
                  setLines([emptyLine(nextKey)])
                  setNextKey((key) => key + 1)
                  setScanNotice('')
                  setOcrText('')
                  setDetectedTotal('')
                  setUnmatchedRows([])
                }}
              >
                <option value="">Seleccionar proveedor</option>
                {suppliers.map((s) => (
                  <option value={s.id} key={s.id}>
                    {s.name}
                  </option>
                ))}
              </select>
            </label>
            <label>
              Estado al recibir
              <select name="status" disabled={busy}>
                <option value="PENDING">Pendiente</option>
                <option value="OVERDUE">Vencida</option>
              </select>
              <small>Si ya fue pagada, registra el pago después de la recepción.</small>
            </label>
            {catalogPending&&<p className="wide" role="status">Cargando productos del proveedor…</p>}
            {catalogErrorMessage&&<p className="wide error" role="alert">{catalogErrorMessage} <button type="button" className="secondary" onClick={()=>refreshCatalog(value=>value+1)}>Reintentar catálogo</button></p>}
            <section className="wide invoice-ocr">
              <div className="invoice-ocr-head">
                <div>
                  <span className="ocr-icon">⌁</span>
                  <div>
                    <h3>Fotografiar factura</h3>
                    <p>
                      El OCR se ejecuta en este navegador. La imagen no se envía
                      ni se guarda.
                    </p>
                  </div>
                </div>
                <label
                  className={`ocr-picker ${!catalogReady || scanning ? 'disabled' : ''}`}
                >
                  📷 {scanning ? 'Procesando…' : 'Tomar foto o elegir imagen'}
                  <input
                    type="file"
                    accept="image/*"
                    capture="environment"
                    disabled={!catalogReady || scanning || busy}
                    onChange={scanInvoice}
                  />
                </label>
              </div>
              {!supplierId && (
                <p className="ocr-hint">
                  Selecciona primero el proveedor para relacionar sus SKU con
                  los productos.
                </p>
              )}
              <details className="ocr-paste">
                <summary>Pegar texto de factura</summary>
                <textarea
                  rows={5}
                  value={manualOcrText}
                  disabled={busy || scanning}
                  onChange={(event) => setManualOcrText(event.target.value)}
                  placeholder="Pega aquí el texto copiado de una factura, PDF u OCR externo."
                />
                <button
                  type="button"
                  className="secondary"
                  disabled={busy || scanning || !catalogReady || !manualOcrText.trim()}
                  onClick={parseManualOcr}
                >
                  Analizar texto
                </button>
              </details>
              {scanning && (
                <div className="ocr-progress" role="status">
                  <span>{scanStatus}</span>
                  {scanProgress !== undefined && (
                    <progress max="100" value={scanProgress} />
                  )}
                  <small>
                    La primera lectura descarga aproximadamente 31 MB y luego
                    queda en caché.
                  </small>
                </div>
              )}
              {(previewUrl || scanNotice || ocrText) && (
                <div className="ocr-result">
                  {previewUrl && (
                    <img src={previewUrl} alt="Vista previa de la factura" />
                  )}
                  <div>
                    {scanNotice && <p className="ocr-notice">{scanNotice}</p>}
                    {detectedTotal && (
                      <p className={`ocr-total ${totalMismatch ? 'warn' : ''}`}>
                        Total detectado:{' '}
                        <strong>{euro.format(Number(detectedTotal))}</strong> ·
                        Total de líneas: <strong>{totalText}</strong>
                        {totalMismatch && (
                          <span>
                            Revisa cantidades y costos antes de guardar.
                          </span>
                        )}
                      </p>
                    )}
                    {unmatchedRows.length > 0 && (
                      <details>
                        <summary>
                          Filas sin relacionar ({unmatchedRows.length})
                        </summary>
                        <ul>
                          {unmatchedRows.map((row, index) => (
                            <li key={index}>{row}</li>
                          ))}
                        </ul>
                      </details>
                    )}
                    {ocrText && (
                      <details>
                        <summary>Ver texto detectado</summary>
                        <pre>{ocrText}</pre>
                      </details>
                    )}
                  </div>
                </div>
              )}
            </section>
            <section className="wide invoice-lines">
              <h3>Ítems de la factura</h3>
              <p className="form-note">
                Selecciona un producto existente o elige “Producto nuevo”. Si el
                OCR encuentra un SKU desconocido, te pedirá aquí los datos
                obligatorios y lo creará junto con la factura.
              </p>
              {lines.map((line, index) => (
                <InvoiceLineEditor
                  key={line.key}
                  line={line}
                  index={index}
                  product={productsById.get(Number(line.productId))}
                  available={available}
                  busy={busy || scanning || catalogPending}
                  canRemove={lines.length > 1}
                  onChange={(patch) => updateLine(line.key, patch)}
                  onRemove={() =>
                    setLines((current) =>
                      current.filter((item) => item.key !== line.key)
                    )
                  }
                />
              ))}
              <button
                type="button"
                className="ghost"
                disabled={busy}
                onClick={() => {
                  setLines((current) => [...current, emptyLine(nextKey)])
                  setNextKey(nextKey + 1)
                }}
              >
                ＋ Agregar ítem
              </button>
            </section>
            <label className="wide">
              Notas
              <input name="notes" disabled={busy} />
            </label>
            <div
              className={`wide invoice-total ${totalMismatch ? 'warn' : ''}`}
            >
              Total: <strong>{totalText}</strong>
              {totalMismatch && (
                <span>
                  El total detectado fue {euro.format(Number(detectedTotal))}
                </span>
              )}
            </div>
            <div className="wide invoice-confirmation">
              <strong>Confirma la información antes de guardar.</strong>
              <span>
                Los productos nuevos, la factura y el stock se guardan juntos al
                pulsar “Registrar factura e ingresar stock”.
              </span>
            </div>
            <div className="wide form-actions">
              <button
                type="button"
                className="secondary"
                disabled={busy || scanning}
                onClick={onClose}
              >
                Cancelar
              </button>
              <button className="primary" disabled={busy || scanning || catalogPending || cents === null}>
                {busy ? 'Registrando…' : 'Registrar factura e ingresar stock'}
              </button>
            </div>
          </form>
        )}
      </section>
    </div>
  )
}
