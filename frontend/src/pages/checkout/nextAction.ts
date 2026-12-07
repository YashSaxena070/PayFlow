import type { NextAction } from '../../lib/types';

/** Gateway scripts the checkout may load, pinned to their official hosts (and allowed by the page's CSP). */
const SDK_SCRIPTS: Record<string, string> = {
  razorpay: 'https://checkout.razorpay.com/v1/checkout.js',
  cashfree: 'https://sdk.cashfree.com/js/v3/cashfree.js',
};

const loading = new Map<string, Promise<void>>();

function loadScript(src: string): Promise<void> {
  let promise = loading.get(src);
  if (!promise) {
    promise = new Promise<void>((resolve, reject) => {
      const script = document.createElement('script');
      script.src = src;
      script.async = true;
      script.onload = () => resolve();
      script.onerror = () => {
        loading.delete(src);
        script.remove();
        reject(new Error('The payment form could not be loaded. Check your connection and try again.'));
      };
      document.head.appendChild(script);
    });
    loading.set(src, promise);
  }
  return promise;
}

/** Gateways only ever send customers to https pages (plain http is allowed for local development). */
function safeUrl(url: string | undefined): string {
  if (!url) throw new Error('The payment link from the gateway is missing.');
  const parsed = new URL(url, window.location.href);
  const local = ['localhost', '127.0.0.1', '[::1]'].includes(parsed.hostname);
  if (parsed.protocol !== 'https:' && !(local && parsed.protocol === 'http:')) throw new Error('The gateway returned an unsafe payment link.');
  return parsed.toString();
}

/**
 * Hands the customer over to the gateway: a redirect, a form post (PayU), or the gateway's own checkout SDK
 * (Razorpay's modal, Cashfree's redirect). `onDismiss` runs when the customer closes an in-page modal.
 */
export async function performNextAction(action: NextAction, { onDismiss }: { onDismiss: () => void }): Promise<void> {
  switch (action.type) {
    case 'REDIRECT':
      window.location.assign(safeUrl(action.url));
      return;
    case 'FORM_POST': {
      const form = document.createElement('form');
      form.method = (action.method ?? 'POST').toLowerCase() === 'get' ? 'get' : 'post';
      form.action = safeUrl(action.url);
      form.style.display = 'none';
      for (const [name, value] of Object.entries(action.fields ?? {})) {
        const input = document.createElement('input');
        input.type = 'hidden';
        input.name = name;
        input.value = value;
        form.appendChild(input);
      }
      document.body.appendChild(form);
      form.submit();
      return;
    }
    case 'SDK': {
      const sdk = action.sdk ?? '';
      const src = SDK_SCRIPTS[sdk];
      if (!src) throw new Error('This payment option is not supported in this browser.');
      await loadScript(src);
      const params = action.params ?? {};
      if (sdk === 'razorpay') {
        if (!window.Razorpay) throw new Error('The payment form could not be started.');
        const existingModal = (params.modal as Record<string, unknown> | undefined) ?? {};
        const instance = new window.Razorpay({ ...params, modal: { ...existingModal, ondismiss: onDismiss } });
        instance.open();
        return;
      }
      if (sdk === 'cashfree') {
        if (!window.Cashfree) throw new Error('The payment form could not be started.');
        const cashfree = window.Cashfree({ mode: String(params.mode ?? 'sandbox') });
        const result = await cashfree.checkout({ paymentSessionId: params.paymentSessionId, redirectTarget: params.redirectTarget ?? '_self' });
        if (result?.error) throw new Error(result.error.message ?? 'The payment could not be started.');
        return;
      }
      throw new Error('This payment option is not supported in this browser.');
    }
    default:
      throw new Error('This payment option is not supported in this browser.');
  }
}
