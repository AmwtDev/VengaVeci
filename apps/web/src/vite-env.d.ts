/// <reference types="vite/client" />

interface ImportMetaEnv {
  /** Sentry DSN for the web app; empty means no error reports are sent. */
  readonly VITE_SENTRY_DSN?: string;
  readonly VITE_SENTRY_ENVIRONMENT?: string;
}
