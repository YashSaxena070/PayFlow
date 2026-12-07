import { useRef, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Undo2 } from 'lucide-react';
import { api, createIdempotencyTracker } from '../../lib/api';
import type { Payment } from '../../lib/types';
import { formatMajorPlain, formatMoney, toMinor } from '../../lib/format';
import { useToast } from '../../app/toast';
import { Modal } from '../../components/ui/Overlay';
import { Button } from '../../components/ui/Button';
import { Field, Input, MoneyInput, SegmentedControl, Select } from '../../components/ui/Form';
import { Callout, errorMessage } from '../../components/ui/Feedback';

const REASONS = [
  { value: 'requested_by_customer', label: 'Requested by customer' },
  { value: 'duplicate', label: 'Duplicate payment' },
  { value: 'fraudulent', label: 'Fraudulent' },
  { value: 'other', label: 'Other' },
];

export function RefundModal({ payment, open, onClose }: { payment: Payment; open: boolean; onClose: () => void }) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const tracker = useRef(createIdempotencyTracker());
  const [mode, setMode] = useState<'full' | 'partial'>('full');
  const [amount, setAmount] = useState(formatMajorPlain(payment.amountRefundable, payment.currency));
  const [reason, setReason] = useState('requested_by_customer');
  const [note, setNote] = useState('');
  const [error, setError] = useState<string | null>(null);

  const partialMinor = toMinor(amount, payment.currency);
  const refundMinor = mode === 'full' ? payment.amountRefundable : partialMinor;
  const invalid = mode === 'partial' && (partialMinor === null || partialMinor <= 0 || partialMinor > payment.amountRefundable);

  const mutation = useMutation({
    mutationFn: () => {
      const body = { amount: mode === 'full' ? undefined : (partialMinor ?? undefined), reason: reason === 'other' ? note.trim() || 'other' : reason };
      return api.refunds.create(payment.id, body, tracker.current.keyFor(body));
    },
    onSuccess: (refund) => {
      tracker.current.reset();
      toast.success(
        refund.status === 'SUCCEEDED' ? 'Refund completed' : 'Refund started',
        refund.status === 'PENDING' ? 'The gateway is processing it; FluxPay updates the status automatically.' : undefined,
      );
      void queryClient.invalidateQueries({ queryKey: ['payment', payment.id] });
      void queryClient.invalidateQueries({ queryKey: ['refunds'] });
      void queryClient.invalidateQueries({ queryKey: ['payments'] });
      onClose();
    },
    onError: (e) => {
      tracker.current.failed(e);
      setError(errorMessage(e));
    },
  });

  return (
    <Modal
      open={open}
      onClose={onClose}
      title="Refund payment"
      description={`Up to ${formatMoney(payment.amountRefundable, payment.currency)} can be refunded to the customer’s original payment method.`}
      icon={<Undo2 />}
      footer={
        <>
          <Button variant="ghost" onClick={onClose}>
            Cancel
          </Button>
          <Button variant="primary" loading={mutation.isPending} disabled={invalid || !refundMinor} onClick={() => mutation.mutate()}>
            Refund {refundMinor && !invalid ? formatMoney(refundMinor, payment.currency) : ''}
          </Button>
        </>
      }
    >
      <div className="space-y-4">
        {error && <Callout tone="bad">{error}</Callout>}
        <SegmentedControl
          layoutId="refund-mode"
          value={mode}
          onChange={setMode}
          options={[
            { value: 'full', label: 'Full refund' },
            { value: 'partial', label: 'Partial refund' },
          ]}
        />
        {mode === 'partial' && (
          <Field label="Amount" htmlFor="refund-amount" error={invalid ? `Enter an amount up to ${formatMoney(payment.amountRefundable, payment.currency)}` : undefined}>
            <MoneyInput id="refund-amount" currency={payment.currency} value={amount} onChange={(e) => setAmount(e.target.value)} invalid={invalid} data-autofocus />
          </Field>
        )}
        <Field label="Reason" htmlFor="refund-reason">
          <Select id="refund-reason" value={reason} onChange={(e) => setReason(e.target.value)}>
            {REASONS.map((r) => (
              <option key={r.value} value={r.value}>
                {r.label}
              </option>
            ))}
          </Select>
        </Field>
        {reason === 'other' && (
          <Field label="Note" htmlFor="refund-note">
            <Input id="refund-note" value={note} onChange={(e) => setNote(e.target.value)} maxLength={200} placeholder="Why is this being refunded?" />
          </Field>
        )}
      </div>
    </Modal>
  );
}
