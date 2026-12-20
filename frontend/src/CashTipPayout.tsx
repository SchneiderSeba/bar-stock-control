import { useEffect, useState, type FormEvent } from 'react'
import { Link, useLocation } from 'react-router-dom'
import { generalApi, tipsApi } from './api'
import type { TipEmployee, TipPeriod } from './types'
import CashTipHoursTable from './CashTipHoursTable'
import CashTipWeeklySummary from './CashTipWeeklySummary'
import { euro, teams } from './cashTipPresentation'
import './tips.css'

const date = (start: string, offset: number) => {
  const d = new Date(`${start}T12:00:00Z`)
  d.setUTCDate(d.getUTCDate() + offset)
  return d.toISOString().slice(0, 10)
}

export default function CashTipPayout() {
  const location = useLocation()
  const [employees, setEmployees] = useState<TipEmployee[]>([]),
    [periods, setPeriods] = useState<TipPeriod[]>([]),
    [selected, setSelected] = useState<number>(),
    [error, setError] = useState(''),
    [busy, setBusy] = useState(false),
    [start, setStart] = useState('')
  const load = async () => {
    const [people, items] = await Promise.all([
      tipsApi.employees(),
      tipsApi.periods()
    ])
    setEmployees(people)
    setPeriods(items)
    setSelected((current) => current ?? items[0]?.id)
  }
  useEffect(() => {
    let active = true
    Promise.all([tipsApi.employees(), tipsApi.periods()])
      .then(([people, items]) => {
        if (active) {
          setEmployees(people)
          setPeriods(items)
          const requested = Number(
            new URLSearchParams(location.search).get('period')
          )
          setSelected(
            items.some((p) => p.id === requested) ? requested : items[0]?.id
          )
        }
      })
      .catch((e) => {
        if (active) setError(e.message)
      })
    return () => {
      active = false
    }
  }, [location.search])
  const period = periods.find((p) => p.id === selected),
    days = period
      ? Array.from({ length: 14 }, (_, i) => date(period.startDate, i))
      : []
  const run = async (action: () => Promise<unknown>) => {
    setBusy(true)
    setError('')
    try {
      await action()
      await load()
    } catch (e) {
      setError(e instanceof Error ? e.message : 'No se pudo guardar')
    } finally {
      setBusy(false)
    }
  }
  const createPeriod = (event: FormEvent) => {
    event.preventDefault()
    void run(async () => {
      const p = await tipsApi.createPeriod(start)
      setSelected(p.id)
      setStart('')
    })
  }
  return (
    <div className="tips-page">
      <div className="tips-toolbar">
        <form onSubmit={createPeriod}>
          <label>
            Nuevo período (lunes)
            <input
              type="date"
              required
              value={start}
              onChange={(e) => setStart(e.target.value)}
            />
          </label>
          <button className="primary" disabled={busy}>
            Crear período
          </button>
        </form>
        <label>
          Período
          <select
            value={selected ?? ''}
            onChange={(e) => setSelected(Number(e.target.value))}
          >
            <option value="">Seleccionar</option>
            {periods.map((p) => (
              <option key={p.id} value={p.id}>
                {p.startDate} · {p.status}
              </option>
            ))}
          </select>
        </label>
      </div>
      {error && (
        <div className="error" role="alert">
          {error}
        </div>
      )}
      <div className="tips-employee-bar">
        <h2>Equipo</h2>
        <Link className="secondary" to="/general/employees">
          Ver y editar empleados
        </Link>
      </div>
      <div className="tips-people">
        {employees.map((e) => (
          <div key={e.id}>
            <Link to={`/general/employees/${e.id}`}>{e.name}</Link>
            <span>
              {teams[e.team]} · {e.active ? 'Activo' : 'Inactivo'}
            </span>
          </div>
        ))}
      </div>
      {!period ? (
        <p className="empty">Crea un período para cargar propinas y horas.</p>
      ) : (
        <>
          <div className="tips-period-head">
            <div>
              <h2>
                {period.startDate} al {date(period.startDate, 13)}
              </h2>
              <span className="status good">{period.status}</span>
            </div>
            <div>
              {period.status === 'DRAFT' ? (
                <>
                  <button
                    className="secondary"
                    disabled={busy}
                    onClick={() =>
                      void run(() => generalApi.importTipShifts(period.id))
                    }
                  >
                    Copiar horas de turnos
                  </button>
                  <button
                    className="primary"
                    disabled={busy || period.errors.length > 0}
                    onClick={() => void run(() => tipsApi.confirm(period.id))}
                  >
                    Confirmar reparto
                  </button>
                </>
              ) : period.status === 'CONFIRMED' ? (
                <button
                  className="primary"
                  disabled={busy}
                  onClick={() => void run(() => tipsApi.pay(period.id))}
                >
                  Marcar pagado
                </button>
              ) : null}
            </div>
          </div>
          {period.errors.length > 0 && (
            <div className="error" role="alert">
              {period.errors.join(' · ')}
            </div>
          )}
          {period.reconstructed && (
            <p className="form-note" role="note">
              Este reparto histórico se reconstruyó con los datos disponibles;
              no hay un registro del cálculo original.
            </p>
          )}
          <CashTipWeeklySummary weeks={[period.week1, period.week2]} />
          <h3>Propinas diarias</h3>
          <div className="tips-days">
            {days.map((day) => (
              <label key={day}>
                {day}
                <input
                  type="number"
                  min="0"
                  step="0.01"
                  disabled={busy || period.status !== 'DRAFT'}
                  defaultValue={
                    period.days.find((d) => d.day === day)?.cash ?? 0
                  }
                  key={`${period.id}-${day}-${period.days.find((d) => d.day === day)?.cash ?? 0}`}
                  onBlur={(e) => {
                    const cash = Number(e.target.value)
                    if (
                      cash !==
                      Number(period.days.find((d) => d.day === day)?.cash ?? 0)
                    )
                      void run(() => tipsApi.setDay(period.id, day, cash))
                  }}
                />
              </label>
            ))}
          </div>
          <CashTipHoursTable
            employees={employees}
            days={days}
            periodId={period.id}
            hours={period.hours}
            editable={!busy && period.status === 'DRAFT'}
            onSetHours={(employeeId, day, hours) =>
              void run(() =>
                tipsApi.setHours(period.id, day, employeeId, hours)
              )
            }
          />
          <h3>Reparto</h3>
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>Empleado</th>
                  <th>Equipo</th>
                  <th>Horas S1 / S2</th>
                  <th>Exacto S1 / S2</th>
                  <th>Efectivo S1 / S2</th>
                  <th>Total</th>
                </tr>
              </thead>
              <tbody>
                {period.payouts.map((p) => (
                  <tr key={p.employeeId}>
                    <td>{p.name}</td>
                    <td>{teams[p.team]}</td>
                    <td>
                      {p.week1Hours} / {p.week2Hours}
                    </td>
                    <td>
                      {euro.format(p.week1Exact)} / {euro.format(p.week2Exact)}
                    </td>
                    <td>
                      {euro.format(p.week1Cash)} / {euro.format(p.week2Cash)}
                    </td>
                    <td>
                      <strong>{euro.format(p.week1Cash + p.week2Cash)}</strong>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </>
      )}
    </div>
  )
}
