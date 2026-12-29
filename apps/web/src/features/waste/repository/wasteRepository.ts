import { ApiError, query, requestJson } from '../../../shared/api/client.ts';
import type { CreateExpense, CreateWaste, Evidence, EvidenceUpload, Expense, ExpensePage, WastePage, WasteRecord } from '../models/waste.ts';

const base = '/api/waste/api/v1';

export const wasteRepository = {
  expenses: (filter: { from?: string; to?: string; category?: string; cursor?: string; limit?: number }, signal?: AbortSignal) =>
    requestJson<ExpensePage>(`${base}/expenses${query({ limit: 50, ...filter })}`, { signal }),
  createExpense: (body: CreateExpense, idempotencyKey: string) =>
    requestJson<Expense>(`${base}/expenses`, { method: 'POST', body, idempotencyKey }),
  waste: (filter: { from?: string; to?: string; cursor?: string }, signal?: AbortSignal) =>
    requestJson<WastePage>(`${base}/waste${query({ limit: 20, ...filter })}`, { signal }),
  createWaste: (body: CreateWaste, idempotencyKey: string) =>
    requestJson<WasteRecord>(`${base}/waste`, { method: 'POST', body, idempotencyKey }),
  evidence: (wasteId: string, signal?: AbortSignal) =>
    requestJson<{ items: Evidence[] }>(`${base}/waste/${encodeURIComponent(wasteId)}/evidence`, { signal }).then((result) => result.items),

  /**
   * Three steps from the AM-68 flow: ask for a 5-minute upload URL, send the
   * file straight to the private bucket, then ask the service to check it.
   */
  async attachPhoto(wasteId: string, file: File): Promise<Evidence> {
    const ticket = await requestJson<EvidenceUpload>(`${base}/waste/${encodeURIComponent(wasteId)}/evidence`, {
      method: 'POST', body: { contentType: file.type, sizeBytes: file.size },
    });
    let upload: Response;
    try {
      upload = await fetch(ticket.uploadUrl, { method: ticket.uploadMethod, headers: ticket.uploadHeaders, body: file });
    } catch {
      throw new ApiError(0, 'No se pudo subir la foto. Revisa tu conexión e inténtalo de nuevo.', 'UPLOAD_FAILED');
    }
    if (!upload.ok) throw new ApiError(upload.status, 'El almacenamiento rechazó la foto. Inténtalo de nuevo.', 'UPLOAD_FAILED');
    return requestJson<Evidence>(
      `${base}/waste/${encodeURIComponent(wasteId)}/evidence/${encodeURIComponent(ticket.evidenceId)}/confirmation`, { method: 'POST' });
  },
};
