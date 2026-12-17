import { Box, Typography } from "@mui/material";
import { DataTable, Grid, Loading, Page, StatCard, fmtBytes, useApi } from "../components/common";

interface Stats {
  total_users: number;
  daily_active_users: number;
  total_videos: number;
  active_jobs: number;
  failed_jobs_24h: number;
  api_cost_usd_30d: number;
  purchases_30d: number;
  credits_purchased_30d: number;
  storage_bytes: number;
  open_reports: number;
}
interface Usage { provider: string; operation: string; calls: number; units: number; estimated_cost_usd: number }
interface Revenue { note: string; by_product: { product_id: string; purchases: number; credits: number }[] }
interface StorageRow { kind: string; files: number; bytes: number }

export default function Overview() {
  const stats = useApi<Stats>("/api/v1/admin/stats");
  const usage = useApi<Usage[]>("/api/v1/admin/provider-usage?days=30");
  const revenue = useApi<Revenue>("/api/v1/admin/revenue?days=30");
  const storage = useApi<StorageRow[]>("/api/v1/admin/storage");
  const s = stats.data;
  return (
    <Page title="Overview">
      <Loading error={stats.error} loading={stats.loading} />
      {s && (
        <Grid>
          <StatCard label="Registered users" value={s.total_users} />
          <StatCard label="Daily active users" value={s.daily_active_users} />
          <StatCard label="Videos generated" value={s.total_videos} />
          <StatCard label="Active jobs" value={s.active_jobs} />
          <StatCard label="Failed jobs (24h)" value={s.failed_jobs_24h} />
          <StatCard label="API cost (30d, est.)" value={`$${s.api_cost_usd_30d.toFixed(2)}`} />
          <StatCard label="Purchases (30d)" value={s.purchases_30d} />
          <StatCard label="Storage used" value={fmtBytes(s.storage_bytes)} />
          <StatCard label="Open reports" value={s.open_reports} />
        </Grid>
      )}
      <Box sx={{ mt: 4 }}>
        <Typography variant="h6" sx={{ mb: 1 }}>AI provider usage (30 days)</Typography>
        <DataTable rows={usage.data ?? []} columns={[
          { key: "provider", label: "Provider" },
          { key: "operation", label: "Operation" },
          { key: "calls", label: "Calls" },
          { key: "units", label: "Units", render: (r) => r.units.toFixed(1) },
          { key: "estimated_cost_usd", label: "Est. cost (USD)", render: (r) => r.estimated_cost_usd.toFixed(4) },
        ]} />
        <Typography variant="caption" color="text.secondary">
          Costs use the per-unit rates set under Configuration → provider_unit_costs_usd. Reconcile with provider invoices.
        </Typography>
      </Box>
      <Box sx={{ mt: 4 }}>
        <Typography variant="h6" sx={{ mb: 1 }}>Verified purchases (30 days)</Typography>
        <DataTable rows={revenue.data?.by_product ?? []} columns={[
          { key: "product_id", label: "Product" },
          { key: "purchases", label: "Purchases" },
          { key: "credits", label: "Credits granted" },
        ]} />
        <Typography variant="caption" color="text.secondary">{revenue.data?.note}</Typography>
      </Box>
      <Box sx={{ mt: 4 }}>
        <Typography variant="h6" sx={{ mb: 1 }}>Storage</Typography>
        <DataTable rows={storage.data ?? []} columns={[
          { key: "kind", label: "Kind" },
          { key: "files", label: "Files" },
          { key: "bytes", label: "Size", render: (r) => fmtBytes(r.bytes) },
        ]} />
      </Box>
    </Page>
  );
}
