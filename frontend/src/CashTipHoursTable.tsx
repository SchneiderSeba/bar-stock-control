import { useMemo } from 'react'
import { indexTipHours } from './cashTipHours'
import { teams } from './cashTipPresentation'
import type { TipEmployee, TipPeriod } from './types'

type Props = {
  employees: TipEmployee[]
  days: string[]
  periodId: number
  hours: TipPeriod['hours']
  editable: boolean
  onSetHours: (employeeId: number, day: string, hours: number) => void
}

export default function CashTipHoursTable({
  employees,
  days,
  periodId,
  hours,
  editable,
  onSetHours
}: Props) {
  const hoursByEmployee = useMemo(() => indexTipHours(hours), [hours])
  return (
    <>
      <h3>Horas por empleado</h3>
      <div className="table-wrap">
        <table className="tips-hours">
          <thead>
            <tr>
              <th>Empleado</th>
              {days.map((day, i) => (
                <th key={day}>
                  {i === 7 ? 'S2 · ' : ''}
                  {day.slice(5)}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {employees
              .filter(
                (employee) =>
                  employee.active || hoursByEmployee.has(employee.id)
              )
              .map((employee) => {
                const employeeHours = hoursByEmployee.get(employee.id)
                return (
                  <tr key={employee.id}>
                    <td>
                      {employee.name}
                      <small>{teams[employee.team]}</small>
                    </td>
                    {days.map((day) => {
                      const current = employeeHours?.get(day) ?? 0
                      return (
                        <td key={day}>
                          <input
                            aria-label={`${employee.name} ${day}`}
                            type="number"
                            min="0"
                            max="24"
                            step="0.25"
                            disabled={!editable}
                            defaultValue={current}
                            key={`${periodId}-${employee.id}-${day}-${current}`}
                            onBlur={(event) => {
                              const hours = Number(event.target.value)
                              if (hours !== Number(current))
                                onSetHours(employee.id, day, hours)
                            }}
                          />
                        </td>
                      )
                    })}
                  </tr>
                )
              })}
          </tbody>
        </table>
      </div>
    </>
  )
}
