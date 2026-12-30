import { ApiError, query, requestJson } from "../../../shared/api/client.js";
const base = '/api/waste/api/v1';
export const wasteRepository = {
    expenses: (filter, signal) => requestJson(`${base}/expenses${query({ limit: 50, ...filter })}`, { signal }),
    createExpense: (body, idempotencyKey) => requestJson(`${base}/expenses`, { method: 'POST', body, idempotencyKey }),
    waste: (filter, signal) => requestJson(`${base}/waste${query({ limit: 20, ...filter })}`, { signal }),
    createWaste: (body, idempotencyKey) => requestJson(`${base}/waste`, { method: 'POST', body, idempotencyKey }),
    evidence: (wasteId, signal) => requestJson(`${base}/waste/${encodeURIComponent(wasteId)}/evidence`, { signal }).then((result) => result.items),
    /**
     * Three steps from the AM-68 flow: ask for a 5-minute upload URL, send the
     * file straight to the private bucket, then ask the service to check it.
     */
    async attachPhoto(wasteId, file) {
        const ticket = await requestJson(`${base}/waste/${encodeURIComponent(wasteId)}/evidence`, {
            method: 'POST', body: { contentType: file.type, sizeBytes: file.size },
        });
        let upload;
        try {
            upload = await fetch(ticket.uploadUrl, { method: ticket.uploadMethod, headers: ticket.uploadHeaders, body: file });
        }
        catch {
            throw new ApiError(0, 'No se pudo subir la foto. Revisa tu conexión e inténtalo de nuevo.', 'UPLOAD_FAILED');
        }
        if (!upload.ok)
            throw new ApiError(upload.status, 'El almacenamiento rechazó la foto. Inténtalo de nuevo.', 'UPLOAD_FAILED');
        return requestJson(`${base}/waste/${encodeURIComponent(wasteId)}/evidence/${encodeURIComponent(ticket.evidenceId)}/confirmation`, { method: 'POST' });
    },
};
