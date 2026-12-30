import * as Sentry from '@sentry/react';

/**
 * Error tracking for the web app (requirement 18, AM-29). Nothing is sent unless the build sets VITE_SENTRY_DSN.
 * No personal data, no session replays, and no performance traces by default.
 */
export function startErrorTracking(): void {
  const dsn = import.meta.env.VITE_SENTRY_DSN;
  if (!dsn) return;
  Sentry.init({
    dsn,
    environment: import.meta.env.VITE_SENTRY_ENVIRONMENT ?? 'local',
    // Keep user details, cookies, headers, bodies and query strings out of the reports.
    dataCollection: { userInfo: false, cookies: false, httpHeaders: false, httpBodies: [], urlQueryParams: false },
    tracesSampleRate: 0,
  });
}

export const ErrorBoundary = Sentry.ErrorBoundary;
