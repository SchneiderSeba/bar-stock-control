import { useEffect, useRef, useState, type FormEvent } from 'react'
import { Link, useLocation } from 'react-router-dom'
import { generalApi, tipsApi } from './api'
import type { TipEmployee, TipPeriod, TipPeriodSummary } from './types'
import CashTipHoursTable from './CashTipHoursTable'
import CashTipWeeklySummary from './CashTipWeeklySummary'
import { teams } from './cashTipPresentation'
import { addDays, euro } from './businessCalendar'
import { selectedTipPeriod, updateTipPeriodSummary } from './cashTipPeriods'
import './tips.css'

type Selection = { search?: string; id?: number; detail?: TipPeriod }

export default function CashTipPayout() {
  const { search } = useLocation()
  const [employees, setEmployees] = useState<TipEmployee[]>([])
  const [periods, setPeriods] = useState<TipPeriodSummary[] | undefined>()
  const [selection, setSelection] = useState<Selection>({})
  const [initialError, setInitialError] = useState('')
  const [detailError, setDetailError] = useState('')
  const [saveError, setSaveError] = useState('')
  const [initialRetry, setInitialRetry] = useState(0)
  const [detailRetry, setDetailRetry] = useState(0)
  const [busy, setBusy] = useState(false)
  const saving = useRef(false)
  const [start, setStart] = useState('')

  useEffect(() => {
    let active = true
    Promise.all([tipsApi.employees(), tipsApi.periodSummaries()])
      .then(([people, items]) => {
        if (!active) return
        setEmployees(people)
        setPeriods(items)
      })
      .catch(error => {
        if (active) setInitialError(error.message)
      })
    return () => { active = false }
  }, [initialRetry])

  useEffect(() => {
    if (!periods) return
    setSelection(previous => previous.search === search
      ? previous
      : { search, id: selectedTipPeriod(periods, search) })
  }, [periods, search])

  useEffect(() => {
    setDetailError('')
    setSaveError('')
  }, [search])

  const { id: selected, detail: period } = selection.search === search ? selection : {}
  const loadedId = period?.id
  useEffect(() => {
    if (selected === undefined || loadedId === selected) return
    let active = true
    tipsApi.period(selected)
      .then(detail => {
        if (active) setSelection(previous => previous.id === selected && previous.search === search
          ? { ...previous, detail }
          : previous)
      })
      .catch(error => {
        if (active) setDetailError(error.message)
      })
    return () => { active = false }
  }, [selected, loadedId, detailRetry, search])

  const days = period
    ? Array.from({ length: 14 }, (_, i) => addDays(period.startDate, i))
    : []
  const run = async (action: () => Promise<TipPeriod>, selectResult = false) => {
    if (saving.current) return
    saving.current = true
    setBusy(true)
    setSaveError('')
    try {
      const updated = await action()
      setPeriods(previous => updateTipPeriodSummary(previous ?? [], updated))
      setSelection(previous => previous.search === search && (selectResult || previous.id === updated.id)
        ? { search, id: updated.id, detail: updated }
        : previous)
      if (selectResult) setStart('')
    } catch (error) {
      setSaveError(error instanceof Error ? error.message : 'No se pudo guardar')
    } finally {
      saving.current = false
      setBusy(false)
    }
  }
  const createPeriod = (event: FormEvent) => {
    event.preventDefault()
    void run(() => tipsApi.createPeriod(start), true)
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
          <button className="primary" disabled={busy || periods === undefined}>
            Crear período
          </button>
        </form>
        <label>
          Período
          <select
            value={selected ?? ''}
            disabled={busy || periods === undefined}
            onChange={event => {
              setDetailError('')
              setSaveError('')
              setSelection({ search, id: event.target.value ? Number(event.target.value) : undefined })
            }}
          >
            <option value="">Seleccionar</option>
            {periods?.map((p) => (
              <option key={p.id} value={p.id}>
                {p.startDate} · {p.status}
              </option>
            ))}
          </select>
        </label>
      </div>
      {initialError && (
        <div className="error" role="alert">
          {initialError}
          <button className="secondary" onClick={() => {
            setInitialError('')
            setInitialRetry(value => value + 1)
          }}>Reintentar carga</button>
        </div>
      )}
      {saveError && <div className="error" role="alert">{saveError}</div>}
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
      {detailError ? (
        <div className="error" role="alert">
          {detailError}
          <button className="secondary" onClick={() => {
            setDetailError('')
            setDetailRetry(value => value + 1)
          }}>Reintentar detalle</button>
        </div>
      ) : !period ? (
        initialError ? null : periods === undefined || selected !== undefined
          ? <p role="status">Cargando reparto…</p>
          : <p className="empty">{periods.length ? 'Selecciona un período.' : 'Crea un período para cargar propinas y horas.'}</p>
      ) : (
        <>
          <div className="tips-period-head">
            <div>
              <h2>
                {period.startDate} al {addDays(period.startDate, 13)}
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
