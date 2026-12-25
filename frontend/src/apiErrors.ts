/** File summary: Converts API error responses into readable messages. */

/** Checks that a JSON value is an object with string-keyed fields. */
export function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

/** Converts an HTTP error body into a readable message. */
export async function readErrorMessage(response: Response): Promise<string> {
  const text = await response.text()
  if (!text) {
    return `Request failed with status ${response.status}.`
  }
  try {
    const payload: unknown = JSON.parse(text)
    if (isRecord(payload) && Array.isArray(payload.errors)) {
      const errors = payload.errors.filter(
        (error): error is { row: number; sku: string; message: string } =>
          isRecord(error) && typeof error.row === 'number' &&
          typeof error.sku === 'string' && typeof error.message === 'string',
      )
      if (errors.length > 0) {
        return errors
          .map((error) => `Row ${error.row}${error.sku ? ` (${error.sku})` : ''}: ${error.message}`)
          .join('\n')
      }
    }
    if (isRecord(payload) && typeof payload.message === 'string' && typeof payload.row === 'number') {
      return `Row ${payload.row}: ${payload.message}`
    }
    if (isRecord(payload) && typeof payload.detail === 'string') return payload.detail
    if (isRecord(payload) && typeof payload.message === 'string') return payload.message
  } catch {
    return text
  }
  return text
}
