import type { TipWeek } from './types'
import { euro } from './cashTipPresentation'

export default function CashTipWeeklySummary({
  weeks
}: {
  weeks: readonly [TipWeek, TipWeek]
}) {
  return (
    <div className="tips-weeks">
      {weeks.map((w, i) => (
        <div key={i}>
          <strong>Semana {i + 1}</strong>
          <span>Propinas {euro.format(w.cash)}</span>
          <span>Sala {euro.format(w.floorPool)}</span>
          <span>Cocina {euro.format(w.kitchenPool)}</span>
          <span>Pago en billetes {euro.format(w.rounded)}</span>
          <span>Remanente {euro.format(w.remainder)}</span>
        </div>
      ))}
    </div>
  )
}
