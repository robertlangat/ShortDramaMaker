import { useState } from "react";
import { Chip, LinearProgress, MenuItem, TextField } from "@mui/material";
import { DataTable, Loading, Page, fmtDate, useApi } from "../components/common";

interface J {
  id: string; type: string; status: string; stage: string | null; progress: number;
  error: string | null; credit_cost: number; credits_refunded: boolean; demo: boolean; created_at: string;
}
const COLORS: Record<string, "default" | "info" | "success" | "error" | "warning"> = {
  queued: "default", running: "info", succeeded: "success", failed: "error", cancelled: "warning",
};

export default function Jobs() {
  const [status, setStatus] = useState("");
  const jobs = useApi<J[]>(`/api/v1/admin/jobs?limit=200${status ? `&status=${status}` : ""}`);
  return (
    <Page title="Generation jobs" actions={
      <TextField select size="small" label="Status" value={status} onChange={(e) => setStatus(e.target.value)} sx={{ minWidth: 160 }}>
        {["", "queued", "running", "succeeded", "failed", "cancelled"].map((s) => (
          <MenuItem key={s} value={s}>{s || "All"}</MenuItem>
        ))}
      </TextField>
    }>
      <Loading error={jobs.error} loading={jobs.loading} />
      <DataTable rows={jobs.data ?? []} columns={[
        { key: "created_at", label: "Created", render: (j) => fmtDate(j.created_at) },
        { key: "type", label: "Type", render: (j) => <>{j.type}{j.demo && <Chip size="small" label="demo" sx={{ ml: 1 }} />}</> },
        { key: "status", label: "Status", render: (j) => <Chip size="small" label={j.status} color={COLORS[j.status]} /> },
        { key: "progress", label: "Progress", render: (j) => <LinearProgress variant="determinate" value={j.progress * 100} sx={{ minWidth: 100 }} /> },
        { key: "stage", label: "Stage" },
        { key: "credit_cost", label: "Credits", render: (j) => `${j.credit_cost}${j.credits_refunded ? " (refunded)" : ""}` },
        { key: "error", label: "Error", render: (j) => j.error?.slice(0, 120) ?? "" },
      ]} />
    </Page>
  );
}
