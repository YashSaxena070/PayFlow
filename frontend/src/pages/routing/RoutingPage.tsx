import { useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import clsx from 'clsx';
import { AnimatePresence, Reorder, motion, useDragControls } from 'framer-motion';
import {
  ArrowDown,
  ArrowUp,
  CornerDownRight,
  Ellipsis,
  FlaskConical,
  GripVertical,
  ListOrdered,
  Pencil,
  Plus,
  Split,
  Trash2,
  TrendingUp,
  Waypoints,
  X,
  type LucideIcon,
} from 'lucide-react';
import { api, isApiError } from '../../lib/api';
import type { Connector, RoutingDecision, RoutingRule, RoutingRuleInput, RoutingStrategy, SimulateRoutingInput, StrategyInfo } from '../../lib/types';
import { formatDateTime, formatMajorPlain, formatPercent, methodLabel, toMinor } from '../../lib/format';
import { COMMON_CURRENCIES, PAYMENT_METHODS, PERMISSIONS } from '../../lib/meta';
import { useHomeCurrency, usePanel } from '../../lib/hooks';
import { useAuth } from '../../app/auth';
import { useToast } from '../../app/toast';
import { useConfirm } from '../../app/confirm';
import { Card, CardHeader, PageHeader } from '../../components/ui/Card';
import { Button, IconButton } from '../../components/ui/Button';
import { ChipSelect, Field, Input, KeyValueEditor, MoneyInput, Select, Switch, Textarea, pairsToRecord } from '../../components/ui/Form';
import { Badge, ModeBadge } from '../../components/ui/Badge';
import { ConnectorMark } from '../../components/ui/Brand';
import { Callout, EmptyState, ErrorState, Skeleton, errorMessage } from '../../components/ui/Feedback';
import { Drawer } from '../../components/ui/Overlay';
import { MenuItem, MenuSeparator, Popover } from '../../components/ui/Menu';

const STRATEGY_ICONS: Record<RoutingStrategy, LucideIcon> = { PRIORITY: ListOrdered, WEIGHTED: Split, SUCCESS_RATE: TrendingUp };
const MAX_RULE_CONNECTORS = 5;
const METADATA_KEY = /^[A-Za-z0-9_.-]{1,40}$/;

function toInput(rule: RoutingRule): RoutingRuleInput {
  return {
    name: rule.name,
    description: rule.description ?? undefined,
    strategy: rule.strategy,
    priority: rule.priority,
    enabled: rule.enabled,
    conditions: rule.conditions,
    connectors: rule.connectors,
    version: rule.version,
  };
}

function connectorLabel(code: string, connectors: Connector[] | undefined) {
  return connectors?.find((c) => c.code === code)?.displayName ?? code;
}

export default function RoutingPage() {
  const { can } = useAuth();
  const manage = can(PERMISSIONS.routingManage);
  const toast = useToast();
  const confirm = useConfirm();
  const queryClient = useQueryClient();
  const panel = usePanel<RoutingRule | null>();

  const rules = useQuery({ queryKey: ['routing', 'rules'], queryFn: api.routing.rules });
  const strategies = useQuery({ queryKey: ['routing', 'strategies'], queryFn: api.routing.strategies, staleTime: Infinity });
  const connectors = useQuery({ queryKey: ['connectors'], queryFn: api.connectors.list, enabled: can(PERMISSIONS.connectorsRead) });

  const refresh = () => void queryClient.invalidateQueries({ queryKey: ['routing', 'rules'] });

  const toggle = useMutation({
    mutationFn: (rule: RoutingRule) => api.routing.updateRule(rule.id, { ...toInput(rule), enabled: !rule.enabled }),
    onSuccess: (rule) => toast.success(rule.enabled ? `“${rule.name}” is on` : `“${rule.name}” is paused`),
    onError: (e) => toast.error(e, 'Could not update the rule'),
    onSettled: refresh,
  });

  const remove = useMutation({
    mutationFn: (rule: RoutingRule) => api.routing.deleteRule(rule.id),
    onSuccess: () => toast.success('Rule deleted'),
    onError: (e) => toast.error(e, 'Could not delete the rule'),
    onSettled: refresh,
  });

  const ordered = useMemo(() => [...(rules.data ?? [])].sort((a, b) => a.priority - b.priority || a.createdAt.localeCompare(b.createdAt)), [rules.data]);
  const nextPriority = Math.min(1000, (ordered[ordered.length - 1]?.priority ?? 0) + 10);

  return (
    <>
      <PageHeader
        title="Routing"
        description="Rules decide which gateway handles each payment. They are checked from top to bottom, and the first rule that matches picks the route. If a gateway fails, FluxPay fails over to the next one on the route."
        actions={
          manage && (
            <Button variant="primary" icon={<Plus className="h-4 w-4" />} onClick={() => panel.show(null)}>
              New rule
            </Button>
          )
        }
      />

      <div className="grid items-start gap-6 xl:grid-cols-[minmax(0,1fr)_400px]">
        <Card>
          <CardHeader title="Rules" description="Lower priority numbers are checked first." icon={<Waypoints />} />
          {rules.isError && !rules.data ? (
            <ErrorState error={rules.error} onRetry={() => void rules.refetch()} />
          ) : !rules.data ? (
            <div className="space-y-4 p-5">
              {[0, 1, 2].map((i) => (
                <Skeleton key={i} className="h-16 rounded-xl" />
              ))}
            </div>
          ) : (
            <>
              {ordered.length === 0 ? (
                <EmptyState
                  compact
                  icon={<Waypoints />}
                  title="No routing rules yet"
                  description="Every payment goes to your connectors in their priority order. Add a rule to send some payments elsewhere, for example UPI to one gateway and cards to another, or to split traffic by weight."
                  action={
                    manage && (
                      <Button variant="primary" icon={<Plus className="h-4 w-4" />} onClick={() => panel.show(null)}>
                        Create a rule
                      </Button>
                    )
                  }
                />
              ) : (
                <ol className="divide-y divide-line">
                  <AnimatePresence initial={false}>
                    {ordered.map((rule, index) => (
                      <RuleRow
                        key={rule.id}
                        rule={rule}
                        index={index}
                        connectors={connectors.data}
                        manage={manage}
                        busy={(toggle.isPending && toggle.variables?.id === rule.id) || (remove.isPending && remove.variables?.id === rule.id)}
                        onEdit={() => panel.show(rule)}
                        onToggle={() => toggle.mutate(rule)}
                        onDelete={async () => {
                          const ok = await confirm({
                            title: `Delete “${rule.name}”?`,
                            description: 'Payments that matched this rule will be routed by the next matching rule, or by connector priority.',
                            confirmLabel: 'Delete rule',
                            tone: 'danger',
                          });
                          if (ok) remove.mutate(rule);
                        }}
                      />
                    ))}
                  </AnimatePresence>
                </ol>
              )}
              <div className="flex items-start gap-4 border-t border-dashed border-line-strong/70 bg-surface-2/60 px-5 py-4">
                <div className="flex h-7 w-7 shrink-0 items-center justify-center rounded-full ring-1 ring-inset ring-line-strong text-ink-3">
                  <CornerDownRight className="h-3.5 w-3.5" />
                </div>
                <div className="min-w-0 flex-1">
                  <div className="text-[13.5px] font-medium text-ink">{ordered.length ? 'When no rule matches' : 'Every payment'}</div>
                  <p className="mt-0.5 text-[12.5px] leading-relaxed text-ink-3">
                    Connectors that can take the payment are tried in their own priority order, failing over on gateway errors.
                  </p>
                </div>
                <Link to="/connectors" className="shrink-0 text-[12.5px] font-medium text-accent-text hover:underline">
                  Connector priorities
                </Link>
              </div>
            </>
          )}
        </Card>

        <Simulator connectors={connectors.data} />
      </div>

      <RuleDrawer
        key={panel.key}
        open={panel.open}
        rule={panel.value}
        strategies={strategies.data}
        connectors={connectors.data}
        defaultPriority={nextPriority}
        onClose={panel.close}
        onSaved={refresh}
      />
    </>
  );
}

function RuleRow({
  rule,
  index,
  connectors,
  manage,
  busy,
  onEdit,
  onToggle,
  onDelete,
}: {
  rule: RoutingRule;
  index: number;
  connectors: Connector[] | undefined;
  manage: boolean;
  busy: boolean;
  onEdit: () => void;
  onToggle: () => void;
  onDelete: () => void;
}) {
  const Icon = STRATEGY_ICONS[rule.strategy] ?? ListOrdered;
  const totalWeight = rule.connectors.reduce((sum, c) => sum + (c.weight ?? 100), 0);
  return (
    <motion.li
      layout
      initial={{ opacity: 0, y: 8 }}
      animate={{ opacity: 1, y: 0 }}
      exit={{ opacity: 0, x: -16, transition: { duration: 0.2 } }}
      transition={{ type: 'spring', stiffness: 380, damping: 34 }}
      className={clsx('group flex items-start gap-4 px-5 py-4 transition-opacity', !rule.enabled && 'opacity-60', busy && 'opacity-50')}
    >
      <div className="flex h-7 w-7 shrink-0 items-center justify-center rounded-full bg-surface-3 text-[12px] font-semibold tabular text-ink-2" title={`Priority ${rule.priority}`}>
        {index + 1}
      </div>
      <div className="min-w-0 flex-1">
        <div className="flex flex-wrap items-center gap-2">
          <button onClick={onEdit} className="truncate text-left text-[14px] font-semibold text-ink hover:underline">
            {rule.name}
          </button>
          <Badge tone="accent" icon={<Icon />}>
            {rule.strategyLabel}
          </Badge>
          {!rule.enabled && <Badge>Paused</Badge>}
          <span className="text-[12px] text-ink-3">Priority {rule.priority}</span>
        </div>
        {rule.description && <p className="mt-0.5 line-clamp-2 text-[13px] text-ink-3">{rule.description}</p>}
        <div className="mt-2.5 flex flex-wrap items-center gap-x-2.5 gap-y-2 text-[12.5px]">
          <span className="rounded-md bg-surface-3 px-2 py-0.5 text-ink-2">
            <span className="text-ink-3">When </span>
            {rule.conditionsSummary}
          </span>
          <span className="text-ink-3" aria-hidden="true">
            →
          </span>
          {rule.connectors.length === 0 ? (
            <span className="text-ink-2">any connector that can take it</span>
          ) : (
            rule.connectors.map((c, i) => (
              <span key={c.connector} className="inline-flex items-center gap-1.5 rounded-full bg-surface py-0.5 pl-0.5 pr-2 ring-1 ring-inset ring-line">
                <ConnectorMark code={c.connector} size="xs" className="!rounded-full" />
                <span className="text-ink-2">{connectorLabel(c.connector, connectors)}</span>
                {rule.strategy === 'WEIGHTED' ? (
                  <span className="tabular text-ink-3">{totalWeight > 0 ? formatPercent((c.weight ?? 100) / totalWeight, 0) : '0%'}</span>
                ) : rule.strategy === 'PRIORITY' ? (
                  <span className="tabular text-ink-3">#{i + 1}</span>
                ) : null}
              </span>
            ))
          )}
        </div>
      </div>
      {manage && (
        <div className="flex shrink-0 items-center gap-1.5">
          <Switch size="sm" checked={rule.enabled} onChange={onToggle} disabled={busy} label={rule.enabled ? `Pause ${rule.name}` : `Turn on ${rule.name}`} />
          <Popover
            trigger={({ toggle }) => (
              <IconButton label={`Actions for ${rule.name}`} size="sm" onClick={toggle}>
                <Ellipsis className="h-4 w-4" />
              </IconButton>
            )}
          >
            {(close) => (
              <>
                <MenuItem icon={<Pencil />} onClick={() => (close(), onEdit())}>
                  Edit rule
                </MenuItem>
                <MenuSeparator />
                <MenuItem icon={<Trash2 />} danger onClick={() => (close(), onDelete())}>
                  Delete
                </MenuItem>
              </>
            )}
          </Popover>
        </div>
      )}
    </motion.li>
  );
}

// ---- Rule editor --------------------------------------------------------------------------------------------------

function RuleDrawer({
  open,
  rule,
  strategies,
  connectors,
  defaultPriority,
  onClose,
  onSaved,
}: {
  open: boolean;
  rule: RoutingRule | null;
  strategies: StrategyInfo[] | undefined;
  connectors: Connector[] | undefined;
  defaultPriority: number;
  onClose: () => void;
  onSaved: () => void;
}) {
  const toast = useToast();
  const conditions = rule?.conditions;
  const ruleCurrency = conditions?.currencies?.length === 1 ? conditions.currencies[0] : null;

  const [name, setName] = useState(rule?.name ?? '');
  const [description, setDescription] = useState(rule?.description ?? '');
  const [strategy, setStrategy] = useState<RoutingStrategy>(rule?.strategy ?? 'PRIORITY');
  const [priority, setPriority] = useState(String(rule?.priority ?? defaultPriority));
  const [enabled, setEnabled] = useState(rule?.enabled ?? true);
  const [currencies, setCurrencies] = useState<string[]>(conditions?.currencies ?? []);
  const [otherCurrency, setOtherCurrency] = useState('');
  const [methods, setMethods] = useState<string[]>(conditions?.paymentMethods ?? []);
  const [minAmount, setMinAmount] = useState(ruleCurrency && conditions?.minAmount != null ? formatMajorPlain(conditions.minAmount, ruleCurrency) : '');
  const [maxAmount, setMaxAmount] = useState(ruleCurrency && conditions?.maxAmount != null ? formatMajorPlain(conditions.maxAmount, ruleCurrency) : '');
  const [metadata, setMetadata] = useState<[string, string][]>(Object.entries(conditions?.metadata ?? {}));
  const [order, setOrder] = useState<string[]>(rule?.connectors.map((c) => c.connector) ?? []);
  const [weights, setWeights] = useState<Record<string, string>>(Object.fromEntries(rule?.connectors.map((c) => [c.connector, String(c.weight ?? 100)]) ?? []));
  const [attempted, setAttempted] = useState(false);
  const [error, setError] = useState<{ message: string; conflict: boolean } | null>(null);

  const currencyOptions = useMemo(() => Array.from(new Set([...COMMON_CURRENCIES, ...currencies])), [currencies]);
  const methodOptions = useMemo(
    () => Array.from(new Set([...PAYMENT_METHODS, ...(connectors ?? []).flatMap((c) => c.methods), ...methods])),
    [connectors, methods],
  );
  const singleCurrency = currencies.length === 1 ? currencies[0] : null;
  const minMinor = minAmount.trim() && singleCurrency ? toMinor(minAmount, singleCurrency) : null;
  const maxMinor = maxAmount.trim() && singleCurrency ? toMinor(maxAmount, singleCurrency) : null;

  const errors: Record<string, string> = {};
  if (!name.trim()) errors.name = 'Give the rule a name.';
  if (!/^\d+$/.test(priority) || Number(priority) < 1 || Number(priority) > 1000) errors.priority = 'Enter a whole number from 1 to 1000.';
  if ((minAmount.trim() || maxAmount.trim()) && !singleCurrency) errors.amount = 'Pick exactly one currency to match on amount.';
  else if (minAmount.trim() && (minMinor === null || minMinor <= 0)) errors.amount = 'Enter a valid minimum amount.';
  else if (maxAmount.trim() && (maxMinor === null || maxMinor <= 0)) errors.amount = 'Enter a valid maximum amount.';
  else if (minMinor !== null && maxMinor !== null && minMinor > maxMinor) errors.amount = 'The minimum is above the maximum.';
  const metaPairs = metadata.filter(([k, v]) => k.trim() || v.trim());
  if (metaPairs.length > 10) errors.metadata = 'Match on at most 10 metadata keys.';
  else if (metaPairs.some(([k]) => !METADATA_KEY.test(k.trim()))) errors.metadata = "Keys may use letters, digits, '_', '-' and '.', up to 40 characters.";
  else if (metaPairs.some(([, v]) => !v.trim() || v.trim().length > 200)) errors.metadata = 'Every key needs a value of up to 200 characters.';
  if (strategy === 'WEIGHTED' && order.length > 0) {
    if (order.some((c) => !/^\d+$/.test(weights[c] ?? '') || Number(weights[c]) > 100)) errors.connectors = 'Weights are whole numbers from 0 to 100.';
    else if (order.every((c) => Number(weights[c]) === 0)) errors.connectors = 'At least one connector needs a weight above 0.';
  }
  const valid = Object.keys(errors).length === 0;
  const shown = (key: string) => (attempted ? errors[key] : undefined);

  const totalWeight = order.reduce((sum, c) => sum + (Number(weights[c]) || 0), 0);
  const available = (connectors ?? []).filter((c) => !order.includes(c.code));

  const save = useMutation({
    mutationFn: () => {
      const input: RoutingRuleInput = {
        name: name.trim(),
        description: description.trim() || undefined,
        strategy,
        priority: Number(priority),
        enabled,
        conditions: {
          currencies,
          paymentMethods: methods,
          minAmount: minMinor,
          maxAmount: maxMinor,
          metadata: pairsToRecord(metaPairs) ?? {},
        },
        connectors: order.map((connector) => ({ connector, weight: Number(weights[connector] ?? 100) })),
        version: rule?.version ?? undefined,
      };
      return rule ? api.routing.updateRule(rule.id, input) : api.routing.createRule(input);
    },
    onSuccess: (saved) => {
      toast.success(rule ? 'Rule saved' : 'Rule created', `“${saved.name}” · ${saved.conditionsSummary}`);
      onSaved();
      onClose();
    },
    onError: (e) => setError({ message: errorMessage(e), conflict: isApiError(e) && e.status === 409 }),
  });

  const submit = () => {
    setAttempted(true);
    setError(null);
    if (valid) save.mutate();
  };

  const addCurrency = () => {
    const code = otherCurrency.trim().toUpperCase();
    if (/^[A-Z]{3}$/.test(code) && !currencies.includes(code)) setCurrencies([...currencies, code]);
    setOtherCurrency('');
  };

  const move = (code: string, delta: -1 | 1) => {
    const index = order.indexOf(code);
    const target = index + delta;
    if (target < 0 || target >= order.length) return;
    const next = [...order];
    [next[index], next[target]] = [next[target], next[index]];
    setOrder(next);
  };

  return (
    <Drawer
      open={open}
      onClose={onClose}
      width="xl"
      title={rule ? 'Edit rule' : 'New routing rule'}
      description={rule ? `Priority ${rule.priority} · last changed ${formatDateTime(rule.updatedAt)}` : 'Match a group of payments and choose where they go.'}
      footer={
        <>
          <Button variant="ghost" onClick={onClose}>
            Cancel
          </Button>
          <Button variant="primary" loading={save.isPending} onClick={submit}>
            {rule ? 'Save rule' : 'Create rule'}
          </Button>
        </>
      }
    >
      <form
        className="space-y-8"
        onSubmit={(e) => {
          e.preventDefault();
          submit();
        }}
      >
        {error && (
          <Callout tone="bad" title={error.conflict ? 'This rule changed while you were editing' : undefined}>
            {error.conflict ? 'Someone else saved this rule. Close the editor and open it again to see their changes.' : error.message}
          </Callout>
        )}

        <section className="grid gap-4 sm:grid-cols-[minmax(0,1fr)_140px]">
          <Field label="Name" htmlFor="rule-name" error={shown('name')}>
            <Input id="rule-name" value={name} onChange={(e) => setName(e.target.value)} maxLength={100} placeholder="UPI in India" invalid={!!shown('name')} data-autofocus />
          </Field>
          <Field label="Priority" htmlFor="rule-priority" error={shown('priority')}>
            <Input id="rule-priority" inputMode="numeric" value={priority} onChange={(e) => setPriority(e.target.value)} invalid={!!shown('priority')} />
          </Field>
          <Field label="Description" htmlFor="rule-description" optional className="sm:col-span-2">
            <Textarea id="rule-description" rows={2} value={description} onChange={(e) => setDescription(e.target.value)} maxLength={500} placeholder="Why this rule exists, for your team." />
          </Field>
          <div className="flex items-center justify-between gap-4 rounded-xl bg-surface-2 px-4 py-3 ring-1 ring-inset ring-line sm:col-span-2">
            <div>
              <div className="text-[13.5px] font-medium">Rule is on</div>
              <div className="text-[12.5px] text-ink-3">Paused rules are skipped.</div>
            </div>
            <Switch checked={enabled} onChange={setEnabled} label="Rule is on" />
          </div>
        </section>

        <section>
          <SectionTitle title="Match payments" description="Every condition you set must hold. Leave everything empty to match every payment." />
          <div className="space-y-5">
            <Field label="Currencies">
              <ChipSelect options={currencyOptions} value={currencies} onChange={setCurrencies} />
              <div className="mt-2 flex max-w-[260px] items-center gap-2">
                <Input
                  value={otherCurrency}
                  onChange={(e) => setOtherCurrency(e.target.value.toUpperCase().slice(0, 3))}
                  onKeyDown={(e) => {
                    if (e.key === 'Enter') {
                      e.preventDefault();
                      addCurrency();
                    }
                  }}
                  placeholder="Other, e.g. MYR"
                  className="font-mono text-[12.5px]"
                  aria-label="Add another currency code"
                />
                <Button size="sm" onClick={addCurrency} disabled={!/^[A-Za-z]{3}$/.test(otherCurrency)}>
                  Add
                </Button>
              </div>
            </Field>
            <Field label="Payment methods">
              <ChipSelect options={methodOptions} value={methods} onChange={setMethods} format={methodLabel} />
            </Field>
            <Field
              label="Amount"
              error={shown('amount')}
              hint={singleCurrency ? `In ${singleCurrency}. Leave either side empty for no limit.` : 'Pick exactly one currency above to match on amount.'}
            >
              <div className="grid grid-cols-2 gap-3">
                <MoneyInput currency={singleCurrency ?? '—'} value={minAmount} onChange={(e) => setMinAmount(e.target.value)} placeholder="Minimum" disabled={!singleCurrency} aria-label="Minimum amount" />
                <MoneyInput currency={singleCurrency ?? '—'} value={maxAmount} onChange={(e) => setMaxAmount(e.target.value)} placeholder="Maximum" disabled={!singleCurrency} aria-label="Maximum amount" />
              </div>
            </Field>
            <Field label="Metadata" optional error={shown('metadata')} hint="Matches payments created with these exact metadata values, e.g. channel = app.">
              <KeyValueEditor value={metadata} onChange={setMetadata} keyPlaceholder="channel" valuePlaceholder="app" max={10} />
            </Field>
          </div>
        </section>

        <section>
          <SectionTitle title="Route" description="How the payment picks a connector." />
          <div role="radiogroup" aria-label="Strategy" className="grid gap-2 sm:grid-cols-3">
            {(strategies ?? []).map((s) => {
              const Icon = STRATEGY_ICONS[s.code] ?? ListOrdered;
              const active = s.code === strategy;
              return (
                <button
                  key={s.code}
                  type="button"
                  role="radio"
                  aria-checked={active}
                  onClick={() => setStrategy(s.code)}
                  className={clsx(
                    'relative flex flex-col items-start justify-start rounded-xl p-3.5 text-left ring-1 ring-inset transition-[box-shadow,background-color] duration-150',
                    active ? 'bg-accent/[0.06] ring-accent/60' : 'ring-line hover:ring-line-strong',
                  )}
                >
                  {active && <motion.span layoutId="strategy-ring" className="absolute inset-0 rounded-xl ring-2 ring-accent" transition={{ type: 'spring', stiffness: 500, damping: 40 }} />}
                  <Icon className={clsx('h-4 w-4', active ? 'text-accent-text' : 'text-ink-3')} />
                  <div className="mt-2 text-[13.5px] font-semibold">{s.label}</div>
                  <div className="mt-1 text-[12px] leading-relaxed text-ink-3">{s.description}</div>
                </button>
              );
            })}
            {!strategies && [0, 1, 2].map((i) => <Skeleton key={i} className="h-[112px] rounded-xl" />)}
          </div>
        </section>

        <section>
          <SectionTitle
            title="Connectors"
            description={
              order.length === 0
                ? 'No connectors picked: the rule uses every connector that can take the payment.'
                : strategy === 'PRIORITY'
                  ? 'Tried in this order. Drag to reorder.'
                  : strategy === 'WEIGHTED'
                    ? 'Traffic is split by weight; the rest stay as fallbacks.'
                    : 'The connector with the best recent success rate goes first.'
            }
          />
          {shown('connectors') && (
            <p className="mb-3 text-[12.5px] text-bad-text" role="alert">
              {shown('connectors')}
            </p>
          )}
          <Reorder.Group axis="y" values={order} onReorder={setOrder} className="space-y-2">
            {order.map((code, index) => (
              <RuleConnectorRow
                key={code}
                code={code}
                index={index}
                count={order.length}
                connector={connectors?.find((c) => c.code === code)}
                weighted={strategy === 'WEIGHTED'}
                weight={weights[code] ?? '100'}
                share={totalWeight > 0 ? (Number(weights[code]) || 0) / totalWeight : 0}
                onWeight={(value) => setWeights((all) => ({ ...all, [code]: value }))}
                onMove={(delta) => move(code, delta)}
                onRemove={() => setOrder(order.filter((c) => c !== code))}
              />
            ))}
          </Reorder.Group>
          {order.length < MAX_RULE_CONNECTORS && available.length > 0 && (
            <Select
              className="mt-3 max-w-[280px]"
              value=""
              aria-label="Add a connector"
              onChange={(e) => {
                const code = e.target.value;
                if (!code) return;
                setOrder([...order, code]);
                setWeights((all) => ({ ...all, [code]: all[code] ?? '100' }));
              }}
            >
              <option value="">+ Add a connector…</option>
              {available.map((c) => (
                <option key={c.code} value={c.code}>
                  {c.displayName}
                  {c.configured ? '' : ' (not connected)'}
                </option>
              ))}
            </Select>
          )}
        </section>
        <button type="submit" hidden />
      </form>
    </Drawer>
  );
}

function SectionTitle({ title, description }: { title: string; description?: string }) {
  return (
    <div className="mb-4 border-b border-line pb-2.5">
      <h3 className="text-[14px] font-semibold">{title}</h3>
      {description && <p className="mt-0.5 text-[12.5px] leading-relaxed text-ink-3">{description}</p>}
    </div>
  );
}

function RuleConnectorRow({
  code,
  index,
  count,
  connector,
  weighted,
  weight,
  share,
  onWeight,
  onMove,
  onRemove,
}: {
  code: string;
  index: number;
  count: number;
  connector: Connector | undefined;
  weighted: boolean;
  weight: string;
  share: number;
  onWeight: (value: string) => void;
  onMove: (delta: -1 | 1) => void;
  onRemove: () => void;
}) {
  const controls = useDragControls();
  const name = connector?.displayName ?? code;
  const problem = connector && (!connector.configured ? 'Not connected yet' : !connector.enabled ? 'Switched off' : !connector.usable ? connector.unavailableReason ?? 'Unavailable' : null);
  return (
    <Reorder.Item
      value={code}
      dragListener={false}
      dragControls={controls}
      className="relative rounded-xl bg-surface ring-1 ring-inset ring-line"
      whileDrag={{ scale: 1.015, boxShadow: '0 12px 32px -12px rgb(0 0 0 / 0.25)', zIndex: 10 }}
      initial={{ opacity: 0, y: -6 }}
      animate={{ opacity: 1, y: 0 }}
      exit={{ opacity: 0, scale: 0.97 }}
    >
      <div className="flex items-center gap-2.5 p-2.5">
        <button
          type="button"
          tabIndex={-1}
          aria-hidden="true"
          onPointerDown={(e) => controls.start(e)}
          className="flex h-7 w-5 cursor-grab touch-none items-center justify-center text-ink-3 hover:text-ink active:cursor-grabbing"
        >
          <GripVertical className="h-4 w-4" />
        </button>
        <span className="w-4 text-center text-[12px] font-semibold tabular text-ink-3">{index + 1}</span>
        <ConnectorMark code={code} size="sm" />
        <div className="min-w-0 flex-1">
          <div className="truncate text-[13.5px] font-medium">{name}</div>
          {problem && <div className="truncate text-[12px] text-warn-text">{problem}</div>}
        </div>
        {weighted && (
          <div className="flex items-center gap-2">
            <Input value={weight} onChange={(e) => onWeight(e.target.value.replace(/[^\d]/g, '').slice(0, 3))} inputMode="numeric" className="!h-8 w-14 text-right tabular" aria-label={`Weight for ${name}`} />
            <span className="w-10 text-right text-[12px] tabular text-ink-3">{formatPercent(share, 0)}</span>
          </div>
        )}
        <div className="flex items-center">
          <IconButton label={`Move ${name} up`} size="sm" disabled={index === 0} onClick={() => onMove(-1)}>
            <ArrowUp className="h-3.5 w-3.5" />
          </IconButton>
          <IconButton label={`Move ${name} down`} size="sm" disabled={index === count - 1} onClick={() => onMove(1)}>
            <ArrowDown className="h-3.5 w-3.5" />
          </IconButton>
          <IconButton label={`Remove ${name}`} size="sm" onClick={onRemove}>
            <X className="h-3.5 w-3.5" />
          </IconButton>
        </div>
      </div>
      {weighted && (
        <div className="mx-2.5 mb-2 h-1 overflow-hidden rounded-full bg-surface-3">
          <motion.div className="h-full rounded-full bg-accent" initial={false} animate={{ width: `${Math.round(share * 100)}%` }} transition={{ type: 'spring', stiffness: 260, damping: 30 }} />
        </div>
      )}
    </Reorder.Item>
  );
}

// ---- Simulator ----------------------------------------------------------------------------------------------------

function Simulator({ connectors }: { connectors: Connector[] | undefined }) {
  const usable = useMemo(() => (connectors ?? []).filter((c) => c.configured && c.enabled), [connectors]);
  const homeCurrency = useHomeCurrency();
  const currencies = useMemo(() => {
    // Without a live connector, any currency can be tried: the simulator then explains why nothing can take it.
    const fromConnectors = usable.length ? Array.from(new Set(usable.flatMap((c) => c.currencies))) : COMMON_CURRENCIES;
    const common = COMMON_CURRENCIES.filter((c) => fromConnectors.includes(c));
    const ordered = [...common, ...fromConnectors.filter((c) => !common.includes(c)).sort()];
    return homeCurrency && ordered.includes(homeCurrency) ? [homeCurrency, ...ordered.filter((c) => c !== homeCurrency)] : ordered;
  }, [usable, homeCurrency]);
  const methods = useMemo(() => Array.from(new Set(usable.flatMap((c) => c.methods))), [usable]);
  const needsEmail = usable.some((c) => c.requiredCustomerFields.some((f) => f.toLowerCase() === 'email'));
  const needsPhone = usable.some((c) => c.requiredCustomerFields.some((f) => f.toLowerCase() === 'phone'));

  const [amount, setAmount] = useState('');
  const [currencyChoice, setCurrency] = useState('');
  const currency = currencyChoice || currencies[0] || 'USD';
  const [method, setMethod] = useState('');
  const [email, setEmail] = useState('');
  const [phone, setPhone] = useState('');
  const [metadata, setMetadata] = useState<[string, string][]>([]);
  const [showMore, setShowMore] = useState(false);

  const minor = toMinor(amount, currency);
  const simulate = useMutation({ mutationFn: (input: SimulateRoutingInput) => api.routing.simulate(input) });

  const run = () => {
    if (!minor || minor <= 0) return;
    simulate.mutate({
      amount: minor,
      currency,
      paymentMethod: method || undefined,
      customer: email.trim() || phone.trim() ? { email: email.trim() || undefined, phone: phone.trim() || undefined } : undefined,
      metadata: pairsToRecord(metadata),
    });
  };

  return (
    <Card className="xl:sticky xl:top-20">
      <CardHeader title="Try a payment" description="See the route a payment would take right now. Nothing is charged." icon={<FlaskConical />} />
      <form
        className="space-y-4 p-5"
        onSubmit={(e) => {
          e.preventDefault();
          run();
        }}
      >
        <div className="grid grid-cols-[minmax(0,1fr)_104px] gap-3">
          <Field label="Amount" htmlFor="sim-amount">
            <MoneyInput id="sim-amount" currency={currency} value={amount} onChange={(e) => setAmount(e.target.value)} placeholder="0.00" />
          </Field>
          <Field label="Currency" htmlFor="sim-currency">
            <Select id="sim-currency" value={currency} onChange={(e) => setCurrency(e.target.value)}>
              {(currencies.length ? currencies : [currency]).map((c) => (
                <option key={c} value={c}>
                  {c}
                </option>
              ))}
            </Select>
          </Field>
        </div>
        <Field label="Payment method" htmlFor="sim-method">
          <Select id="sim-method" value={method} onChange={(e) => setMethod(e.target.value)}>
            <option value="">Customer chooses at checkout</option>
            {methods.map((m) => (
              <option key={m} value={m}>
                {methodLabel(m)}
              </option>
            ))}
          </Select>
        </Field>
        <button type="button" onClick={() => setShowMore((v) => !v)} className="text-[12.5px] font-medium text-accent-text hover:underline" aria-expanded={showMore}>
          {showMore ? 'Hide customer and metadata' : 'Add customer and metadata'}
        </button>
        <AnimatePresence initial={false}>
          {showMore && (
            <motion.div initial={{ height: 0, opacity: 0 }} animate={{ height: 'auto', opacity: 1 }} exit={{ height: 0, opacity: 0 }} className="space-y-4 overflow-hidden">
              <div className="grid grid-cols-2 gap-3 pt-1">
                <Field label="Customer email" htmlFor="sim-email" hint={needsEmail ? 'Some connectors need it.' : undefined}>
                  <Input id="sim-email" type="email" value={email} onChange={(e) => setEmail(e.target.value)} placeholder="name@example.com" />
                </Field>
                <Field label="Customer phone" htmlFor="sim-phone" hint={needsPhone ? 'Some connectors need it.' : undefined}>
                  <Input id="sim-phone" type="tel" value={phone} onChange={(e) => setPhone(e.target.value)} placeholder="+91 98765 43210" />
                </Field>
              </div>
              <Field label="Metadata">
                <KeyValueEditor value={metadata} onChange={setMetadata} max={10} />
              </Field>
            </motion.div>
          )}
        </AnimatePresence>
        <Button type="submit" variant="primary" className="w-full" loading={simulate.isPending} disabled={!minor || minor <= 0} icon={<Waypoints className="h-4 w-4" />}>
          Show route
        </Button>
        {simulate.isError && <Callout tone="bad">{errorMessage(simulate.error)}</Callout>}
      </form>
      <AnimatePresence mode="wait">
        {simulate.data && <DecisionView key={simulate.submittedAt} decision={simulate.data} connectors={connectors} />}
      </AnimatePresence>
    </Card>
  );
}

function DecisionView({ decision, connectors }: { decision: RoutingDecision; connectors: Connector[] | undefined }) {
  const routed = decision.route.length > 0;
  return (
    <motion.div
      initial={{ opacity: 0, y: 8 }}
      animate={{ opacity: 1, y: 0 }}
      exit={{ opacity: 0, y: -4, transition: { duration: 0.15 } }}
      transition={{ duration: 0.35, ease: [0.16, 1, 0.3, 1] }}
      className="border-t border-line p-5"
      aria-live="polite"
    >
      {routed ? (
        <>
          <div className="flex flex-wrap items-center gap-2">
            {decision.ruleName ? <Badge tone="accent">Rule · {decision.ruleName}</Badge> : <Badge>Connector priority</Badge>}
            <Badge tone="neutral">{decision.strategyLabel}</Badge>
          </div>
          <p className="mt-2.5 text-[13px] leading-relaxed text-ink-2">{decision.summary}</p>
        </>
      ) : (
        <Callout tone="warn">{decision.summary}</Callout>
      )}

      {routed && (
        <ol className="mt-4">
          {decision.route.map((step, i) => (
            <motion.li
              key={step.connector}
              initial={{ opacity: 0, x: -10 }}
              animate={{ opacity: 1, x: 0 }}
              transition={{ delay: 0.12 + i * 0.09, duration: 0.35, ease: [0.16, 1, 0.3, 1] }}
              className="relative flex gap-3 pb-4 last:pb-0"
            >
              {i < decision.route.length - 1 && (
                <motion.span
                  aria-hidden="true"
                  className="absolute left-4 top-9 w-px origin-top bg-line-strong"
                  style={{ bottom: 2 }}
                  initial={{ scaleY: 0 }}
                  animate={{ scaleY: 1 }}
                  transition={{ delay: 0.2 + i * 0.09, duration: 0.3 }}
                />
              )}
              <div className="relative">
                <ConnectorMark code={step.connector} size="md" />
                {i === 0 && <span className="absolute -right-1 -top-1 h-3 w-3 rounded-full bg-good ring-2 ring-surface" aria-hidden="true" />}
              </div>
              <div className="min-w-0 flex-1 pt-0.5">
                <div className="flex flex-wrap items-center gap-2">
                  <span className="text-[13.5px] font-semibold">{step.displayName}</span>
                  <ModeBadge mode={step.mode} />
                  {i === 0 ? <span className="text-[12px] font-medium text-good-text">First choice</span> : <span className="text-[12px] text-ink-3">Fallback {i}</span>}
                </div>
                {step.note && <p className="mt-0.5 text-[12.5px] leading-relaxed text-ink-3">{step.note}</p>}
              </div>
            </motion.li>
          ))}
        </ol>
      )}

      {decision.excluded.length > 0 && (
        <div className="mt-5">
          <div className="mb-2 text-[12px] font-medium uppercase tracking-[0.06em] text-ink-3">Not eligible</div>
          <ul className="space-y-2">
            {decision.excluded.map((e) => (
              <li key={e.connector} className="flex items-start gap-2.5 text-[12.5px]">
                <ConnectorMark code={e.connector} size="xs" className="mt-px opacity-60" />
                <span className="min-w-0">
                  <span className="font-medium text-ink-2">{connectorLabel(e.connector, connectors)}</span>
                  <span className="text-ink-3"> · {e.reason}</span>
                </span>
              </li>
            ))}
          </ul>
        </div>
      )}
    </motion.div>
  );
}
