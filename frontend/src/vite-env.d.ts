/// <reference types="vite/client" />

interface ImportMetaEnv {
  /** Origin of the FluxPay API when it is not served from the same origin (for example https://api.example.com). */
  readonly VITE_API_URL?: string;
}

interface ImportMeta {
  readonly env: ImportMetaEnv;
}

interface RazorpayInstance {
  open(): void;
  on(event: string, handler: (response: unknown) => void): void;
}

interface CashfreeInstance {
  checkout(options: Record<string, unknown>): Promise<{ error?: { message?: string }; redirect?: boolean }>;
}

interface Window {
  Razorpay?: new (options: Record<string, unknown>) => RazorpayInstance;
  Cashfree?: (options: { mode: string }) => CashfreeInstance;
}
