/**
 * One way to call the microservices through the BFF. The BFF adds the access
 * token; the browser never sees it. Errors follow DEC-37:
 * { code, message, details, correlationId, timestamp }.
 */
export class ApiError extends Error {
  readonly status: number;
  readonly code: string | undefined;
  readonly details: string[];
  readonly correlationId: string | undefined;

  constructor(status: number, message: string, code?: string, details: string[] = [], correlationId?: string) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
    this.details = details;
    this.correlationId = correlationId;
  }
}

export type RequestOptions = {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';
  body?: unknown;
  /** Sent as Idempotency-Key so a retried command is recorded once. */
  idempotencyKey?: string;
  signal?: AbortSignal;
};

export function newId(): string {
  return crypto.randomUUID();
}

export async function requestJson<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const correlationId = newId();
  const headers: Record<string, string> = { accept: 'application/json', 'x-correlation-id': correlationId };
  if (options.body !== undefined) headers['content-type'] = 'application/json';
  if (options.idempotencyKey) headers['idempotency-key'] = options.idempotencyKey;
  let response: Response;
  try {
    response = await fetch(path, {
      method: options.method ?? 'GET',
      credentials: 'same-origin',
      headers,
      body: options.body === undefined ? undefined : JSON.stringify(options.body),
      signal: options.signal,
    });
  } catch (cause) {
    if ((cause as Error).name === 'AbortError') throw cause;
    throw new ApiError(0, 'No hay conexión con el servidor. Revisa tu red e inténtalo de nuevo.', 'NETWORK');
  }
  const text = await response.text();
  let data: Record<string, unknown> = {};
  try {
    data = text ? (JSON.parse(text) as Record<string, unknown>) : {};
  } catch {
    // Not JSON: the status decides below.
  }
  if (!response.ok) {
    const code = typeof data.code === 'string' ? data.code : undefined;
    const details = Array.isArray(data.details) ? data.details.map(String) : [];
    throw new ApiError(response.status, friendlyMessage(response.status, code, data.message), code, details,
      typeof data.correlationId === 'string' ? data.correlationId : correlationId);
  }
  return data as T;
}

const messagesByCode: Record<string, string> = {
  SESSION_REQUIRED: 'Tu sesión terminó. Vuelve a iniciar sesión.',
  UPSTREAM_UNAVAILABLE: 'Este servicio no está disponible ahora. Inténtalo en un momento.',
  ORIGIN_REJECTED: 'La solicitud no salió de esta página.',
  PRICE_MISMATCH: 'El precio de un producto cambió. Actualicé la lista; revisa la nota y vuelve a cobrar.',
  PRODUCT_NOT_FOR_SALE: 'Un producto ya no está a la venta.',
  CATALOG_UNAVAILABLE: 'El catálogo no respondió a tiempo, así que la venta no se registró.',
  IDEMPOTENCY_KEY_REUSED: 'Esta venta ya se intentó con otros datos. Vuelve a cobrar.',
  EVIDENCE_LIMIT_REACHED: 'Esta merma ya tiene 5 fotos.',
  EVIDENCE_REJECTED: 'La foto no es una imagen válida o pesa más de 10 MB.',
  EVIDENCE_NOT_UPLOADED: 'La foto todavía no terminó de subir.',
  TENANT_REQUIRED: 'Tu cuenta todavía no pertenece a una tienda.',
};

function friendlyMessage(status: number, code: string | undefined, serverMessage: unknown): string {
  if (code && messagesByCode[code]) return messagesByCode[code]!;
  if (status === 401) return messagesByCode.SESSION_REQUIRED!;
  if (status === 403) return 'Tu rol no tiene permiso para esta acción.';
  if (status === 404) return 'No encontramos ese registro.';
  if (status >= 500) return 'El servicio tuvo un problema. Inténtalo en un momento.';
  return typeof serverMessage === 'string' && serverMessage ? serverMessage : `La solicitud no se completó (${status}).`;
}

/** Builds a query string, leaving out empty values and repeating arrays. */
export function query(params: Record<string, string | number | undefined | null | ReadonlyArray<string>>): string {
  const search = new URLSearchParams();
  for (const [key, value] of Object.entries(params)) {
    if (value === undefined || value === null || value === '') continue;
    if (Array.isArray(value)) value.forEach((item) => search.append(key, item));
    else search.set(key, String(value));
  }
  const text = search.toString();
  return text ? `?${text}` : '';
}
