export type ShiftWriteResult =
  | {status: 'write-failed'; message: string}
  | {status: 'saved'}
  | {status: 'refresh-failed'; message: string}

function message(error: unknown, fallback: string) {
  return error instanceof Error ? error.message : fallback
}

export async function refreshAfterShiftWrite(refresh: () => Promise<unknown>): Promise<ShiftWriteResult> {
  try {
    await refresh()
    return {status: 'saved'}
  } catch (error) {
    return {status: 'refresh-failed', message: message(error, 'No se pudo recargar')}
  }
}

export async function saveAndRefreshShift(
  write: () => Promise<unknown>,
  refresh: () => Promise<unknown>,
): Promise<ShiftWriteResult> {
  try {
    await write()
  } catch (error) {
    return {status: 'write-failed', message: message(error, 'No se pudo guardar')}
  }
  return refreshAfterShiftWrite(refresh)
}
