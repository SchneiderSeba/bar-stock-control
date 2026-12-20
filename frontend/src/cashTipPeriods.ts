import type { TipPeriodSummary } from './types'

export function selectedTipPeriod(periods: TipPeriodSummary[], search: string) {
  const requested = Number(new URLSearchParams(search).get('period'))
  return periods.find(period => period.id === requested)?.id ?? periods[0]?.id
}

export function updateTipPeriodSummary(
  periods: TipPeriodSummary[],
  { id, startDate, status }: TipPeriodSummary
): TipPeriodSummary[] {
  const summary = { id, startDate, status }
  if (periods.some(period => period.id === id)) {
    return periods.map(period => period.id === id ? summary : period)
  }
  return [...periods, summary].sort((a, b) => b.startDate.localeCompare(a.startDate))
}
