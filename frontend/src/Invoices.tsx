import ProductLink from './ProductLink'
import {
  useEffect,
  useRef,
  useState,
  type ChangeEvent,
  type FormEvent
} from 'react'
import { NavLink } from 'react-router-dom'
import type { OCR, ProgressInfo } from 'runonweb/ocr'
import { api } from './api'
import { purchaseUnit, stockUnit } from './inventory'
import {
  parseInvoiceOcr,
  parseInvoiceOcrText,
  type InvoiceOcrCatalogItem,
  type InvoiceOcrDraft
} from './invoiceOcr'
import type { Invoice, Product, Supplier } from './types'

const euro = new Intl.NumberFormat('en-IE', {
  style: 'currency',
  currency: 'EUR'
})
type Line = {
  key: number
  productId: string
  quantity: string
  unitCost: string
  supplierSku: string
  isNew: boolean
  newSku: string
  newName: string
  category: string
  unit: string
  volumeMl: string
  kegSizeLitres: string
  minimumStock: string
  sellingPrice: string
  ocrSource?: string
  ocrConfidence?: number
}
const emptyLine = (key: number): Line => ({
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
  invoices,
  products,
  suppliers,
  reload
}: {
  invoices: Invoice[]
  products: Product[]
  suppliers: Supplier[]
  reload: () => Promise<void>
}) {
  const [open, setOpen] = useState(false)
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
            {invoices.map((i) => (
              <tr key={i.id}>
                <td>{i.invoiceNumber}</td>
                <td>{i.supplier.name}</td>
                <td>{i.invoiceDate}</td>
                <td>
                  <details>
                    <summary>{i.items.length} líneas</summary>
                    {i.items.map((item) => (
                      <p key={item.id}>
                        {item.supplierSku || item.product.sku} ·{' '}
                        <ProductLink
                          id={item.product.id}
                          name={item.product.name}
                        />
                        <br />
                        {item.quantity} {purchaseUnit(item.product)} ×{' '}
                        {euro.format(item.unitCost)}
                      </p>
                    ))}
                  </details>
                </td>
                <td>{i.status}</td>
                <td>{euro.format(i.total)}</td>
              </tr>
            ))}
            {!invoices.length && (
              <tr>
                <td colSpan={6} className="empty">
                  Sin facturas. Crea los ítems en Productos y registra la
                  primera entrega.
                </td>
              </tr>
            )}
          </tbody>
        </table>
      </div>
      {open && (
        <InvoiceForm
          products={products}
          suppliers={suppliers}
          onClose={() => setOpen(false)}
          onDone={async () => {
            setOpen(false)
            await reload()
          }}
        />
      )}
    </>
  )
}

function InvoiceForm({
  products,
  suppliers,
  onClose,
  onDone
}: {
  products: Product[]
  suppliers: Supplier[]
  onClose: () => void
  onDone: () => Promise<void>
}) {
  const [lines, setLines] = useState<Line[]>([emptyLine(1)]),
    [nextKey, setNextKey] = useState(2),
    [busy, setBusy] = useState(false),
    [error, setError] = useState('')
  const [supplierId, setSupplierId] = useState(''),
    [invoiceNumber, setInvoiceNumber] = useState(''),
    [invoiceDate, setInvoiceDate] = useState(
      new Date().toISOString().slice(0, 10)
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
  const available = products.flatMap((product) =>
    product.supplierSkus
      .filter((entry) => entry.supplier.id === Number(supplierId))
      .map((entry) => ({ product, sku: entry.sku }))
  )
  const total = lines.reduce(
    (sum, line) => sum + Number(line.quantity) * Number(line.unitCost),
    0
  )
  const totalMismatch =
    detectedTotal && Math.abs(Number(detectedTotal) - total) > 0.01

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

  const change = (key: number, field: keyof Line, value: string | boolean) =>
    setLines((current) =>
      current.map((line) =>
        line.key === key ? { ...line, [field]: value } : line
      )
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
    if (!supplierId) {
      setError('Selecciona el proveedor antes de fotografiar la factura.')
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
    if (!supplierId) {
      setError('Selecciona el proveedor antes de pegar texto de factura.')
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
              Estado
              <select name="status" disabled={busy}>
                <option value="PENDING">Pendiente</option>
                <option value="PAID">Pagada</option>
                <option value="OVERDUE">Vencida</option>
              </select>
            </label>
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
                  className={`ocr-picker ${!supplierId || scanning ? 'disabled' : ''}`}
                >
                  📷 {scanning ? 'Procesando…' : 'Tomar foto o elegir imagen'}
                  <input
                    type="file"
                    accept="image/*"
                    capture="environment"
                    disabled={!supplierId || scanning || busy}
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
                  disabled={busy || scanning || !manualOcrText.trim()}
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
                        Total de líneas: <strong>{euro.format(total)}</strong>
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
              {lines.map((line, index) => {
                const product = products.find(
                  (p) => p.id === Number(line.productId)
                )
                const unit = line.isNew ? line.unit : product?.unit
                const kegSize = line.isNew
                  ? Number(line.kegSizeLitres)
                  : product?.kegSizeLitres
                const received =
                  Number(line.quantity) * (unit === 'keg' ? kegSize || 50 : 1)
                const needsReview = Boolean(
                  line.ocrSource &&
                    (!line.quantity ||
                      !line.unitCost ||
                      (line.ocrConfidence ?? 1) < 0.7)
                )
                return (
                  <div
                    className={`invoice-line ${line.ocrSource ? 'ocr-line' : ''} ${line.isNew ? 'new-product-line' : ''} ${needsReview ? 'needs-review' : ''}`}
                    key={line.key}
                  >
                    <label>
                      Producto {index + 1}
                      <select
                        aria-label={`Producto ${index + 1}`}
                        required
                        value={
                          line.isNew
                            ? '__new__'
                            : line.productId
                              ? JSON.stringify([
                                  line.productId,
                                  line.supplierSku
                                ])
                              : ''
                        }
                        disabled={busy}
                        onChange={(e) => {
                          if (e.target.value === '__new__') {
                            setLines((current) =>
                              current.map((item) =>
                                item.key === line.key
                                  ? {
                                      ...item,
                                      isNew: true,
                                      productId: '',
                                      supplierSku:
                                        item.supplierSku || item.newSku
                                    }
                                  : item
                              )
                            )
                            return
                          }
                          const [productId, sku] = e.target.value
                            ? JSON.parse(e.target.value)
                            : ['', '']
                          setLines((current) =>
                            current.map((item) =>
                              item.key === line.key
                                ? {
                                    ...item,
                                    isNew: false,
                                    productId,
                                    supplierSku: sku
                                  }
                                : item
                            )
                          )
                        }}
                      >
                        <option value="">Seleccionar ítem</option>
                        {available.map(({ product: p, sku }) => (
                          <option
                            key={p.id + ':' + sku}
                            value={JSON.stringify([String(p.id), sku])}
                          >
                            {sku} · {p.name} ({purchaseUnit(p)})
                          </option>
                        ))}
                        <option value="__new__">
                          ＋ Producto nuevo / SKU desconocido
                        </option>
                      </select>
                    </label>
                    <label>
                      Cantidad {product ? `(${purchaseUnit(product)})` : ''}
                      <input
                        aria-label={`Cantidad ${index + 1}`}
                        type="number"
                        min="0.001"
                        step="0.001"
                        required
                        value={line.quantity}
                        disabled={busy}
                        onChange={(e) =>
                          change(line.key, 'quantity', e.target.value)
                        }
                      />
                    </label>
                    <label>
                      Costo por {product ? purchaseUnit(product) : 'unidad'} (€)
                      <input
                        aria-label={`Costo ${index + 1}`}
                        type="number"
                        min="0"
                        step="0.01"
                        required
                        value={line.unitCost}
                        disabled={busy}
                        onChange={(e) =>
                          change(line.key, 'unitCost', e.target.value)
                        }
                      />
                    </label>
                    <button
                      type="button"
                      className="ghost"
                      aria-label={`Quitar ítem ${index + 1}`}
                      disabled={busy || lines.length === 1}
                      onClick={() =>
                        setLines((current) =>
                          current.filter((item) => item.key !== line.key)
                        )
                      }
                    >
                      Quitar
                    </button>
                    {line.isNew && (
                      <section className="wide new-product-fields">
                        <h4>Completa el producto nuevo</h4>
                        <label>
                          SKU del proveedor
                          <input
                            required
                            maxLength={50}
                            value={line.supplierSku}
                            disabled={busy}
                            onChange={(e) => {
                              change(line.key, 'supplierSku', e.target.value)
                              change(line.key, 'newSku', e.target.value)
                            }}
                          />
                        </label>
                        <label>
                          SKU interno
                          <input
                            required
                            maxLength={50}
                            value={line.newSku}
                            disabled={busy}
                            onChange={(e) =>
                              change(line.key, 'newSku', e.target.value)
                            }
                          />
                        </label>
                        <label>
                          Nombre
                          <input
                            required
                            maxLength={140}
                            value={line.newName}
                            disabled={busy}
                            onChange={(e) =>
                              change(line.key, 'newName', e.target.value)
                            }
                          />
                        </label>
                        <label>
                          Categoría
                          <input
                            required
                            maxLength={80}
                            value={line.category}
                            disabled={busy}
                            onChange={(e) =>
                              change(line.key, 'category', e.target.value)
                            }
                          />
                        </label>
                        <label>
                          Formato
                          <select
                            required
                            value={line.unit}
                            disabled={busy}
                            onChange={(e) =>
                              change(line.key, 'unit', e.target.value)
                            }
                          >
                            <option value="unit">Unidad</option>
                            <option value="bottle">Botella</option>
                            <option value="case">Caja</option>
                            <option value="L">Litros</option>
                            <option value="keg">Keg</option>
                          </select>
                        </label>
                        {line.unit === 'keg' ? (
                          <label>
                            Tamaño del keg
                            <select
                              value={line.kegSizeLitres}
                              disabled={busy}
                              onChange={(e) =>
                                change(
                                  line.key,
                                  'kegSizeLitres',
                                  e.target.value
                                )
                              }
                            >
                              <option value="50">50 L</option>
                              <option value="30">30 L</option>
                              <option value="20">20 L</option>
                            </select>
                          </label>
                        ) : (
                          line.unit !== 'L' && (
                            <label>
                              Mililitros por {line.unit}
                              <input
                                type="number"
                                min="1"
                                step="1"
                                required
                                value={line.volumeMl}
                                disabled={busy}
                                onChange={(e) =>
                                  change(line.key, 'volumeMl', e.target.value)
                                }
                              />
                            </label>
                          )
                        )}
                        <label>
                          Stock mínimo
                          <input
                            type="number"
                            min="0"
                            step="0.001"
                            required
                            value={line.minimumStock}
                            disabled={busy}
                            onChange={(e) =>
                              change(line.key, 'minimumStock', e.target.value)
                            }
                          />
                        </label>
                        <label>
                          Precio de venta (€)
                          <input
                            type="number"
                            min="0"
                            step="0.01"
                            required
                            value={line.sellingPrice}
                            disabled={busy}
                            onChange={(e) =>
                              change(line.key, 'sellingPrice', e.target.value)
                            }
                          />
                        </label>
                      </section>
                    )}
                    {line.ocrSource && (
                      <small className="wide ocr-source">
                        {needsReview && <strong>Revisar · </strong>}Detectado
                        por OCR ({Math.round((line.ocrConfidence ?? 0) * 100)}
                        %): {line.ocrSource}
                      </small>
                    )}
                    {product && (
                      <div className="selected-product-reference">
                        <ProductLink id={product.id} name={product.name} />
                      </div>
                    )}
                    {(product || line.isNew) && (
                      <small className="wide">
                        Entrada: {received.toLocaleString('es')}{' '}
                        {unit === 'keg' ? 'L' : unit || 'unidades'} · Subtotal:{' '}
                        {euro.format(
                          Number(line.quantity) * Number(line.unitCost)
                        )}
                      </small>
                    )}
                  </div>
                )
              })}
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
              Total: <strong>{euro.format(total)}</strong>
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
              <button className="primary" disabled={busy || scanning}>
                {busy ? 'Registrando…' : 'Registrar factura e ingresar stock'}
              </button>
            </div>
          </form>
        )}
      </section>
    </div>
  )
}
