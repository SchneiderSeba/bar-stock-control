import ProductLink from './ProductLink'
import { purchaseUnit } from './inventory'
import type { InvoiceProduct } from './types'

import { euro } from './businessCalendar'
import { invoiceLineCents, centsToEuros } from './invoiceMoney'

export type InvoiceLine = {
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
type Props = {
  line: InvoiceLine
  index: number
  product: InvoiceProduct | undefined
  available: { product: InvoiceProduct; sku: string }[]
  busy: boolean
  canRemove: boolean
  onChange: (patch: Partial<InvoiceLine>) => void
  onRemove: () => void
}

export default function InvoiceLineEditor({
  line,
  index,
  product,
  available,
  busy,
  canRemove,
  onChange,
  onRemove
}: Props) {
  const unit = line.isNew ? line.unit : product?.unit
  const kegSize = line.isNew
    ? Number(line.kegSizeLitres)
    : product?.kegSizeLitres
  const received = Number(line.quantity) * (unit === 'keg' ? kegSize || 50 : 1)
  const subtotal = invoiceLineCents(line.quantity, line.unitCost)
  const needsReview = Boolean(
    line.ocrSource &&
      (!line.quantity || !line.unitCost || (line.ocrConfidence ?? 1) < 0.7)
  )

  function selectProduct(value: string) {
    if (value === '__new__') {
      onChange({
        isNew: true,
        productId: '',
        supplierSku: line.supplierSku || line.newSku
      })
      return
    }
    const [productId, supplierSku]: [string, string] = value
      ? JSON.parse(value)
      : ['', '']
    onChange({ isNew: false, productId, supplierSku })
  }

  return (
    <div
      className={`invoice-line ${line.ocrSource ? 'ocr-line' : ''} ${line.isNew ? 'new-product-line' : ''} ${needsReview ? 'needs-review' : ''}`}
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
                ? JSON.stringify([line.productId, line.supplierSku])
                : ''
          }
          disabled={busy}
          onChange={(e) => selectProduct(e.target.value)}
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
          <option value="__new__">＋ Producto nuevo / SKU desconocido</option>
        </select>
      </label>
      <label>
        Cantidad {product ? `(${purchaseUnit(product)})` : ''}
        <input
          aria-label={`Cantidad ${index + 1}`}
          type="number"
          min="0.001"
          max="999999999.999"
          step="0.001"
          required
          value={line.quantity}
          disabled={busy}
          onChange={(e) => onChange({ quantity: e.target.value })}
        />
      </label>
      <label>
        Costo por {product ? purchaseUnit(product) : 'unidad'} (€)
        <input
          aria-label={`Costo ${index + 1}`}
          type="number"
          min="0"
          max="9999999999.99"
          step="0.01"
          required
          value={line.unitCost}
          disabled={busy}
          onChange={(e) => onChange({ unitCost: e.target.value })}
        />
      </label>
      <button
        type="button"
        className="ghost"
        aria-label={`Quitar ítem ${index + 1}`}
        disabled={busy || !canRemove}
        onClick={onRemove}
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
              onChange={(e) =>
                onChange({
                  supplierSku: e.target.value,
                  newSku: e.target.value
                })
              }
            />
          </label>
          <label>
            SKU interno
            <input
              required
              maxLength={50}
              value={line.newSku}
              disabled={busy}
              onChange={(e) => onChange({ newSku: e.target.value })}
            />
          </label>
          <label>
            Nombre
            <input
              required
              maxLength={140}
              value={line.newName}
              disabled={busy}
              onChange={(e) => onChange({ newName: e.target.value })}
            />
          </label>
          <label>
            Categoría
            <input
              required
              maxLength={80}
              value={line.category}
              disabled={busy}
              onChange={(e) => onChange({ category: e.target.value })}
            />
          </label>
          <label>
            Formato
            <select
              required
              value={line.unit}
              disabled={busy}
              onChange={(e) => onChange({ unit: e.target.value })}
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
                onChange={(e) => onChange({ kegSizeLitres: e.target.value })}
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
                  onChange={(e) => onChange({ volumeMl: e.target.value })}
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
              onChange={(e) => onChange({ minimumStock: e.target.value })}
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
              onChange={(e) => onChange({ sellingPrice: e.target.value })}
            />
          </label>
        </section>
      )}
      {line.ocrSource && (
        <small className="wide ocr-source">
          {needsReview && <strong>Revisar · </strong>}Detectado por OCR (
          {Math.round((line.ocrConfidence ?? 0) * 100)}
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
          {subtotal === null ? '—' : euro.format(centsToEuros(subtotal))}
        </small>
      )}
    </div>
  )
}
