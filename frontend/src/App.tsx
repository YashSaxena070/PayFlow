import { lazy, Suspense } from 'react';
import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom';
import { QueryClientProvider } from '@tanstack/react-query';
import { queryClient } from './app/query';
import { ThemeProvider } from './app/theme';
import { ToastProvider } from './app/toast';
import { AuthProvider } from './app/auth';
import { ConfirmProvider } from './app/confirm';
import { AppShell, FullScreenLoader, RequireAuth } from './components/layout/AppShell';
import { DevelopersIndex, RequirePermission } from './components/layout/Guards';
import { PERMISSIONS } from './lib/meta';

const LandingPage = lazy(() => import('./pages/landing/LandingPage'));
const LoginPage = lazy(() => import('./pages/auth/LoginPage'));
const RegisterPage = lazy(() => import('./pages/auth/RegisterPage'));
const VerifyEmailPage = lazy(() => import('./pages/auth/VerifyEmailPage'));
const CheckoutPage = lazy(() => import('./pages/checkout/CheckoutPage'));
const NotFoundPage = lazy(() => import('./pages/NotFoundPage'));

const DashboardPage = lazy(() => import('./pages/dashboard/DashboardPage'));
const PaymentsPage = lazy(() => import('./pages/payments/PaymentsPage'));
const PaymentDetailPage = lazy(() => import('./pages/payments/PaymentDetailPage'));
const RefundsPage = lazy(() => import('./pages/refunds/RefundsPage'));
const ReconciliationPage = lazy(() => import('./pages/reconciliation/ReconciliationPage'));
const ConnectorsPage = lazy(() => import('./pages/connectors/ConnectorsPage'));
const RoutingPage = lazy(() => import('./pages/routing/RoutingPage'));
const DevelopersLayout = lazy(() => import('./pages/developers/DevelopersLayout'));
const ApiKeysPage = lazy(() => import('./pages/developers/ApiKeysPage'));
const WebhooksPage = lazy(() => import('./pages/developers/WebhooksPage'));
const WebhookDetailPage = lazy(() => import('./pages/developers/WebhookDetailPage'));
const EventsPage = lazy(() => import('./pages/developers/EventsPage'));
const GatewayLogsPage = lazy(() => import('./pages/developers/GatewayLogsPage'));
const SettingsLayout = lazy(() => import('./pages/settings/SettingsLayout'));
const GeneralSettingsPage = lazy(() => import('./pages/settings/GeneralSettingsPage'));
const TeamPage = lazy(() => import('./pages/settings/TeamPage'));
const SecurityPage = lazy(() => import('./pages/settings/SecurityPage'));
const AuditLogPage = lazy(() => import('./pages/settings/AuditLogPage'));

const P = PERMISSIONS;

export default function App() {
  return (
    <QueryClientProvider client={queryClient}>
      <ThemeProvider>
        <ToastProvider>
          <AuthProvider>
            <ConfirmProvider>
              <BrowserRouter>
                <Suspense fallback={<FullScreenLoader />}>
                  <Routes>
                    <Route path="/" element={<LandingPage />} />
                    <Route path="/login" element={<LoginPage />} />
                    <Route path="/register" element={<RegisterPage />} />
                    <Route path="/verify-email" element={<VerifyEmailPage />} />
                    <Route path="/pay/:paymentId" element={<CheckoutPage />} />

                    <Route
                      element={
                        <RequireAuth>
                          <AppShell />
                        </RequireAuth>
                      }
                    >
                      <Route
                        path="/dashboard"
                        element={
                          <RequirePermission permission={P.analyticsRead} redirect>
                            <DashboardPage />
                          </RequirePermission>
                        }
                      />
                      <Route path="/payments" element={<RequirePermission permission={P.paymentsRead}><PaymentsPage /></RequirePermission>} />
                      <Route path="/payments/:id" element={<RequirePermission permission={P.paymentsRead}><PaymentDetailPage /></RequirePermission>} />
                      <Route path="/refunds" element={<RequirePermission permission={P.refundsRead}><RefundsPage /></RequirePermission>} />
                      <Route path="/reconciliation" element={<RequirePermission permission={P.reconciliationRead}><ReconciliationPage /></RequirePermission>} />
                      <Route path="/connectors" element={<RequirePermission permission={P.connectorsRead}><ConnectorsPage /></RequirePermission>} />
                      <Route path="/routing" element={<RequirePermission permission={P.routingRead}><RoutingPage /></RequirePermission>} />

                      <Route path="/developers" element={<DevelopersLayout />}>
                        <Route index element={<DevelopersIndex />} />
                        <Route path="api-keys" element={<RequirePermission permission={P.developersManage}><ApiKeysPage /></RequirePermission>} />
                        <Route path="webhooks" element={<RequirePermission permission={P.eventsRead}><WebhooksPage /></RequirePermission>} />
                        <Route path="webhooks/:id" element={<RequirePermission permission={P.eventsRead}><WebhookDetailPage /></RequirePermission>} />
                        <Route path="events" element={<RequirePermission permission={P.eventsRead}><EventsPage /></RequirePermission>} />
                        <Route path="gateway-logs" element={<RequirePermission permission={P.eventsRead}><GatewayLogsPage /></RequirePermission>} />
                      </Route>

                      <Route path="/settings" element={<SettingsLayout />}>
                        <Route index element={<GeneralSettingsPage />} />
                        <Route path="team" element={<RequirePermission permission={P.teamManage}><TeamPage /></RequirePermission>} />
                        <Route path="security" element={<SecurityPage />} />
                        <Route path="audit-log" element={<RequirePermission permission={P.auditRead}><AuditLogPage /></RequirePermission>} />
                      </Route>

                      {/* Older dashboard links. */}
                      <Route path="/providers" element={<Navigate to="/connectors" replace />} />
                      <Route path="/routing-rules" element={<Navigate to="/routing" replace />} />
                      <Route path="/audit-logs" element={<Navigate to="/settings/audit-log" replace />} />
                    </Route>

                    <Route path="*" element={<NotFoundPage />} />
                  </Routes>
                </Suspense>
              </BrowserRouter>
            </ConfirmProvider>
          </AuthProvider>
        </ToastProvider>
      </ThemeProvider>
    </QueryClientProvider>
  );
}
